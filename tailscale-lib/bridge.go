package tsnetbridge

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net"
	"os"
	"runtime/debug"
	"strconv"
	"strings"
	"sync"
	"time"

	"tailscale.com/ipn"
	"tailscale.com/net/netmon"
	"tailscale.com/tsnet"
)

// StatusCallback receives lifecycle updates from the embedded Tailscale node.
type StatusCallback interface {
	OnStateChanged(state string, selfIp string, message string)
	OnAuthURL(url string)
	OnLog(line string)
}

type tcpForwarder struct {
	targetAddr string
	listener   net.Listener
	localPort  int
}

var (
	mu           sync.Mutex
	server       *tsnet.Server
	cancelWatch  context.CancelFunc
	currentState = "STOPPED"
	currentIP    = ""
	currentDir   = ""
	activeCb     StatusCallback
	forwarders   = map[string]*tcpForwarder{}
	dnsServers   = []string{"1.1.1.1:53", "8.8.8.8:53"}
	dnsMu        sync.RWMutex
	ifacesMu     sync.RWMutex
	androidIfs   []netmon.Interface
)

func init() {
	// Register an Android-safe interface getter so Tailscale's netmon NEVER calls
	// Go's net.Interfaces() -> netlinkrib (blocked by SELinux on Android 11-16!).
	netmon.RegisterInterfaceGetter(func() ([]netmon.Interface, error) {
		ifacesMu.RLock()
		copied := make([]netmon.Interface, len(androidIfs))
		copy(copied, androidIfs)
		ifacesMu.RUnlock()
		if len(copied) > 0 {
			return copied, nil
		}
		// Minimal fallback before Android pushes its first interface snapshot
		_, loNet, _ := net.ParseCIDR("127.0.0.1/8")
		return []netmon.Interface{
			{
				Interface: &net.Interface{
					Index: 1,
					MTU:   65536,
					Name:  "lo",
					Flags: net.FlagUp | net.FlagLoopback | net.FlagRunning,
				},
				AltAddrs: []net.Addr{loNet},
			},
		}, nil
	})

	// Android does not have /etc/resolv.conf, so configure Go's pure resolver
	// to dial Android's active DNS servers (passed from Kotlin) with public fallbacks.
	net.DefaultResolver = &net.Resolver{
		PreferGo: true,
		Dial: func(ctx context.Context, network, address string) (net.Conn, error) {
			d := &net.Dialer{Timeout: 4 * time.Second}
			dnsMu.RLock()
			servers := append([]string(nil), dnsServers...)
			dnsMu.RUnlock()

			var lastErr error
			for _, srv := range servers {
				conn, err := d.DialContext(ctx, "udp", srv)
				if err == nil {
					return conn, nil
				}
				lastErr = err
			}
			// Final TCP fallback if UDP DNS is blocked on carrier
			for _, srv := range servers {
				conn, err := d.DialContext(ctx, "tcp", srv)
				if err == nil {
					return conn, nil
				}
				lastErr = err
			}
			if lastErr != nil {
				return nil, lastErr
			}
			return d.DialContext(ctx, network, address)
		},
	}
}

// UpdateAndroidNetwork pushes Android's active interfaces, default route, gateway, and DNS servers
// from Java/Kotlin ConnectivityManager & NetworkInterface into Tailscale's netmon (avoids netlinkrib).
// interfacesSpec format: one interface per line: "name|index|mtu|isUp|isLoopback|cidr1,cidr2"
func UpdateAndroidNetwork(interfacesSpec string, defaultIfName string, defaultGateway string, dnsCsv string) {
	if strings.TrimSpace(dnsCsv) != "" {
		SetDnsServers(dnsCsv)
	}
	updateAndroidDefaultRoute(strings.TrimSpace(defaultIfName), strings.TrimSpace(defaultGateway))

	parsed := make([]netmon.Interface, 0, 8)
	for _, rawLine := range strings.Split(interfacesSpec, "\n") {
		line := strings.TrimSpace(rawLine)
		if line == "" {
			continue
		}
		parts := strings.Split(line, "|")
		if len(parts) < 6 {
			continue
		}
		name := strings.TrimSpace(parts[0])
		if name == "" {
			continue
		}
		idx, _ := strconv.Atoi(strings.TrimSpace(parts[1]))
		if idx <= 0 {
			idx = len(parsed) + 1
		}
		mtu, _ := strconv.Atoi(strings.TrimSpace(parts[2]))
		if mtu <= 0 {
			mtu = 1500
		}
		isUp := strings.TrimSpace(parts[3]) == "1"
		isLoopback := strings.TrimSpace(parts[4]) == "1"

		var flags net.Flags
		if isUp {
			flags |= net.FlagUp | net.FlagRunning
		}
		if isLoopback {
			flags |= net.FlagLoopback
		} else {
			flags |= net.FlagBroadcast | net.FlagMulticast
		}

		addrs := make([]net.Addr, 0, 4)
		for _, cidr := range strings.Split(parts[5], ",") {
			c := strings.TrimSpace(cidr)
			if c == "" {
				continue
			}
			ip, ipNet, err := net.ParseCIDR(c)
			if err == nil && ip != nil && ipNet != nil {
				addrs = append(addrs, &net.IPNet{IP: ip, Mask: ipNet.Mask})
			}
		}

		parsed = append(parsed, netmon.Interface{
			Interface: &net.Interface{
				Index: idx,
				MTU:   mtu,
				Name:  name,
				Flags: flags,
			},
			AltAddrs: addrs,
		})
	}

	if len(parsed) > 0 {
		ifacesMu.Lock()
		androidIfs = parsed
		ifacesMu.Unlock()
	}
}

// SetDnsServers updates the DNS server list (comma-separated IPs from Android LinkProperties).
func SetDnsServers(csvServers string) {
	parsed := make([]string, 0, 6)
	seen := map[string]bool{}
	for _, raw := range strings.Split(csvServers, ",") {
		ip := strings.TrimSpace(raw)
		if ip == "" {
			continue
		}
		if net.ParseIP(ip) == nil {
			continue
		}
		addr := net.JoinHostPort(ip, "53")
		if !seen[addr] {
			seen[addr] = true
			parsed = append(parsed, addr)
		}
	}
	for _, fallback := range []string{"1.1.1.1:53", "8.8.8.8:53", "9.9.9.9:53"} {
		if !seen[fallback] {
			seen[fallback] = true
			parsed = append(parsed, fallback)
		}
	}
	dnsMu.Lock()
	dnsServers = parsed
	dnsMu.Unlock()
}

// Start boots the embedded Tailscale tsnet node inside the app process.
func Start(stateDir string, hostname string, authKey string, dnsCsv string, cb StatusCallback) (retErr error) {
	defer func() {
		if r := recover(); r != nil {
			stack := string(debug.Stack())
			msg := fmt.Sprintf("PANIC in tsnet.Start: %v\n%s", r, stack)
			if cb != nil {
				cb.OnLog(msg)
			}
			retErr = fmt.Errorf("tsnet panic: %v | %s", r, firstStackLines(stack, 8))
		}
	}()
	if dnsCsv != "" {
		SetDnsServers(dnsCsv)
	}
	if strings.TrimSpace(stateDir) == "" {
		return errors.New("stateDir is empty")
	}
	if strings.TrimSpace(hostname) == "" {
		hostname = "camlan-android"
	}

	Stop()

	if err := os.MkdirAll(stateDir, 0o700); err != nil {
		return fmt.Errorf("mkdir stateDir: %w", err)
	}
	// Android app processes have no /tmp, TMPDIR, HOME, or TS_LOGS_DIR;
	// set them to stateDir so logpolicy.LogsDir and os.MkdirTemp never panic.
	_ = os.Setenv("TS_LOGS_DIR", stateDir)
	_ = os.Setenv("TMPDIR", stateDir)
	_ = os.Setenv("HOME", stateDir)
	_ = os.Setenv("XDG_CONFIG_HOME", stateDir)
	_ = os.Setenv("XDG_CACHE_HOME", stateDir)

	srv := &tsnet.Server{
		Dir:       stateDir,
		Hostname:  strings.TrimSpace(hostname),
		AuthKey:   strings.TrimSpace(authKey),
		Ephemeral: false,
		Logf: func(format string, args ...any) {
			if cb == nil {
				return
			}
			msg := fmt.Sprintf(format, args...)
			// Only forward important lifecycle/auth/error log lines to avoid spam
			lower := strings.ToLower(msg)
			if strings.Contains(lower, "auth") ||
				strings.Contains(lower, "login") ||
				strings.Contains(lower, "error") ||
				strings.Contains(lower, "failed") ||
				strings.Contains(lower, "derp") ||
				strings.Contains(lower, "state") {
				cb.OnLog(msg)
			}
		},
	}

	if err := srv.Start(); err != nil {
		return fmt.Errorf("tsnet start: %w", err)
	}

	lc, err := srv.LocalClient()
	if err != nil {
		_ = srv.Close()
		return fmt.Errorf("tsnet local client: %w", err)
	}

	watchCtx, cancel := context.WithCancel(context.Background())

	mu.Lock()
	server = srv
	cancelWatch = cancel
	currentState = "STARTING"
	currentIP = ""
	currentDir = stateDir
	activeCb = cb
	mu.Unlock()

	if cb != nil {
		cb.OnStateChanged("STARTING", "", "Đang khởi động Tailscale nội bộ...")
	}

	go func() {
		watcher, err := lc.WatchIPNBus(watchCtx, ipn.NotifyInitialState)
		if err != nil {
			if watchCtx.Err() == nil {
				mu.Lock()
				currentState = "ERROR"
				mu.Unlock()
				if cb != nil {
					cb.OnStateChanged("ERROR", "", "Lỗi kết nối Tailscale: "+err.Error())
				}
			}
			return
		}
		defer watcher.Close()

		lastAuthURL := ""
		loginRequested := false
		for {
			n, err := watcher.Next()
			if err != nil {
				if watchCtx.Err() == nil && cb != nil {
					cb.OnLog("WatchIPNBus ended: " + err.Error())
				}
				return
			}

			if n.BrowseToURL != nil && *n.BrowseToURL != "" && *n.BrowseToURL != lastAuthURL {
				lastAuthURL = *n.BrowseToURL
				mu.Lock()
				currentState = "NEEDS_LOGIN"
				mu.Unlock()
				if cb != nil {
					cb.OnAuthURL(lastAuthURL)
					cb.OnStateChanged("NEEDS_LOGIN", "", "Bấm Đăng nhập để xác thực tài khoản Tailscale")
				}
			}

			if n.State != nil {
				switch *n.State {
				case ipn.Running:
					loginRequested = false
					ip4, _ := srv.TailscaleIPs()
					ipStr := ""
					if ip4.IsValid() {
						ipStr = ip4.String()
					}
					mu.Lock()
					currentState = "CONNECTED"
					currentIP = ipStr
					mu.Unlock()
					if cb != nil {
						cb.OnStateChanged("CONNECTED", ipStr, "Đã kết nối Tailscale ("+ipStr+")")
					}
				case ipn.NeedsLogin:
					mu.Lock()
					currentState = "NEEDS_LOGIN"
					currentIP = ""
					mu.Unlock()
					if cb != nil {
						cb.OnStateChanged("NEEDS_LOGIN", "", "Cần đăng nhập tài khoản Tailscale")
					}
					if !loginRequested && strings.TrimSpace(authKey) == "" {
						loginRequested = true
						go func() {
							reqCtx, reqCancel := context.WithTimeout(watchCtx, 15*time.Second)
							defer reqCancel()
							_ = lc.StartLoginInteractive(reqCtx)
						}()
					}
				case ipn.NeedsMachineAuth:
					mu.Lock()
					currentState = "NEEDS_LOGIN"
					mu.Unlock()
					if cb != nil {
						cb.OnStateChanged("NEEDS_LOGIN", "", "Cần duyệt thiết bị trên trang quản trị Tailscale")
					}
				case ipn.Starting:
					mu.Lock()
					currentState = "STARTING"
					mu.Unlock()
					if cb != nil {
						cb.OnStateChanged("STARTING", "", "Đang kết nối mạng Tailscale...")
					}
				case ipn.Stopped:
					mu.Lock()
					currentState = "STOPPED"
					currentIP = ""
					mu.Unlock()
					if cb != nil {
						cb.OnStateChanged("STOPPED", "", "Tailscale đã dừng")
					}
				}
			}

			// Also refresh IP once Tailscale assigns 100.x.x.x after Running
			mu.Lock()
			needIP := currentState == "CONNECTED" && currentIP == ""
			mu.Unlock()
			if needIP {
				ip4, _ := srv.TailscaleIPs()
				if ip4.IsValid() {
					ipStr := ip4.String()
					mu.Lock()
					currentIP = ipStr
					mu.Unlock()
					if cb != nil {
						cb.OnStateChanged("CONNECTED", ipStr, "Đã kết nối Tailscale ("+ipStr+")")
					}
				}
			}
		}
	}()

	return nil
}

// Stop closes all local forwarders and shuts down the embedded Tailscale node.
func Stop() {
	mu.Lock()
	cancel := cancelWatch
	cancelWatch = nil
	srv := server
	server = nil
	cb := activeCb
	currentState = "STOPPED"
	currentIP = ""
	fwds := forwarders
	forwarders = map[string]*tcpForwarder{}
	mu.Unlock()

	if cancel != nil {
		cancel()
	}
	for _, f := range fwds {
		_ = f.listener.Close()
	}
	if srv != nil {
		_ = srv.Close()
	}
	if cb != nil {
		cb.OnStateChanged("STOPPED", "", "Tailscale đã tắt")
	}
}

// Logout logs out the current Tailscale node and wipes persisted credentials.
func Logout(stateDir string) error {
	mu.Lock()
	srv := server
	dir := stateDir
	if dir == "" {
		dir = currentDir
	}
	mu.Unlock()

	if srv != nil {
		if lc, err := srv.LocalClient(); err == nil {
			ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
			_ = lc.Logout(ctx)
			cancel()
		}
	}
	Stop()
	if dir != "" {
		_ = os.RemoveAll(dir)
	}
	return nil
}

// IsConnected returns true when the embedded Tailscale node is running and authenticated.
func IsConnected() bool {
	mu.Lock()
	defer mu.Unlock()
	return server != nil && currentState == "CONNECTED"
}

// GetState returns the current state string.
func GetState() string {
	mu.Lock()
	defer mu.Unlock()
	return currentState
}

// GetSelfIP returns this node's Tailscale IPv4 address (100.x.x.x).
func GetSelfIP() string {
	mu.Lock()
	defer mu.Unlock()
	return currentIP
}

// RequestLogin triggers interactive browser login URL generation if currently waiting to authenticate.
func RequestLogin() error {
	mu.Lock()
	srv := server
	mu.Unlock()
	if srv == nil {
		return errors.New("tailscale is not started")
	}
	lc, err := srv.LocalClient()
	if err != nil {
		return err
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	return lc.StartLoginInteractive(ctx)
}

// EnsureForwarder creates (or reuses) a local 127.0.0.1 TCP port forwarding
// traffic transparently over Tailscale to targetHost:targetPort.
func EnsureForwarder(targetHost string, targetPort int32) (int32, error) {
	host := strings.TrimSpace(targetHost)
	if host == "" || targetPort <= 0 || targetPort > 65535 {
		return 0, errors.New("invalid target host/port")
	}
	targetAddr := net.JoinHostPort(host, strconv.Itoa(int(targetPort)))

	mu.Lock()
	srv := server
	if srv == nil {
		mu.Unlock()
		return 0, errors.New("tailscale is not started")
	}
	if existing, ok := forwarders[targetAddr]; ok {
		port := existing.localPort
		mu.Unlock()
		return int32(port), nil
	}

	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		mu.Unlock()
		return 0, fmt.Errorf("listen loopback: %w", err)
	}
	localPort := ln.Addr().(*net.TCPAddr).Port
	fwd := &tcpForwarder{
		targetAddr: targetAddr,
		listener:   ln,
		localPort:  localPort,
	}
	forwarders[targetAddr] = fwd
	mu.Unlock()

	go serveForwarder(srv, fwd)
	return int32(localPort), nil
}

func serveForwarder(srv *tsnet.Server, fwd *tcpForwarder) {
	for {
		clientConn, err := fwd.listener.Accept()
		if err != nil {
			return
		}
		go proxyConnection(srv, clientConn, fwd.targetAddr)
	}
}

func proxyConnection(srv *tsnet.Server, clientConn net.Conn, targetAddr string) {
	defer clientConn.Close()
	if tc, ok := clientConn.(*net.TCPConn); ok {
		_ = tc.SetNoDelay(true)
		_ = tc.SetKeepAlive(true)
		_ = tc.SetKeepAlivePeriod(20 * time.Second)
	}

	dialCtx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	remoteConn, err := srv.Dial(dialCtx, "tcp", targetAddr)
	cancel()
	if err != nil {
		return
	}
	defer remoteConn.Close()

	var wg sync.WaitGroup
	wg.Add(2)
	go func() {
		defer wg.Done()
		_, _ = io.Copy(remoteConn, clientConn)
		if cw, ok := remoteConn.(interface{ CloseWrite() error }); ok {
			_ = cw.CloseWrite()
		}
	}()
	go func() {
		defer wg.Done()
		_, _ = io.Copy(clientConn, remoteConn)
		if cw, ok := clientConn.(interface{ CloseWrite() error }); ok {
			_ = cw.CloseWrite()
		}
	}()
	wg.Wait()
}

// ProbeTarget dials targetHost:targetPort through Tailscale and reports latency or error.
func ProbeTarget(targetHost string, targetPort int32, timeoutMs int32) string {
	mu.Lock()
	srv := server
	st := currentState
	mu.Unlock()

	if srv == nil || st != "CONNECTED" {
		return "ERR|Tailscale chưa kết nối (trạng thái: " + st + ")"
	}
	if timeoutMs < 1000 {
		timeoutMs = 5000
	}
	targetAddr := net.JoinHostPort(strings.TrimSpace(targetHost), strconv.Itoa(int(targetPort)))
	start := time.Now()
	ctx, cancel := context.WithTimeout(context.Background(), time.Duration(timeoutMs)*time.Millisecond)
	defer cancel()

	conn, err := srv.Dial(ctx, "tcp", targetAddr)
	if err != nil {
		return "ERR|" + err.Error()
	}
	_ = conn.Close()
	return fmt.Sprintf("OK|%dms", time.Since(start).Milliseconds())
}

// GetPeersSummary returns a concise human-readable summary of peers & subnet routers in this tailnet.
func GetPeersSummary() string {
	mu.Lock()
	srv := server
	mu.Unlock()

	if srv == nil {
		return "Tailscale chưa bật."
	}
	lc, err := srv.LocalClient()
	if err != nil {
		return "Lỗi đọc trạng thái: " + err.Error()
	}
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	st, err := lc.Status(ctx)
	if err != nil {
		return "Lỗi lấy danh sách thiết bị: " + err.Error()
	}

	var sb strings.Builder
	if st.Self != nil && len(st.Self.TailscaleIPs) > 0 {
		sb.WriteString("Thiết bị này: ")
		sb.WriteString(st.Self.HostName)
		sb.WriteString(" (")
		sb.WriteString(st.Self.TailscaleIPs[0].String())
		sb.WriteString(")\n")
	}

	if len(st.Peer) == 0 {
		sb.WriteString("Chưa thấy thiết bị nào khác trong tài khoản Tailscale.")
		return sb.String()
	}

	onlineCount := 0
	subnetFound := false
	for _, peer := range st.Peer {
		statusIcon := "Offline"
		if peer.Online {
			statusIcon = "Online"
			onlineCount++
		}
		ipStr := ""
		if len(peer.TailscaleIPs) > 0 {
			ipStr = peer.TailscaleIPs[0].String()
		}
		routes := []string{}
		if peer.PrimaryRoutes != nil {
			for i := 0; i < peer.PrimaryRoutes.Len(); i++ {
				r := peer.PrimaryRoutes.At(i).String()
				routes = append(routes, r)
				subnetFound = true
			}
		}
		sb.WriteString("• ")
		sb.WriteString(peer.HostName)
		if ipStr != "" {
			sb.WriteString(" (")
			sb.WriteString(ipStr)
			sb.WriteString(")")
		}
		sb.WriteString(" — ")
		sb.WriteString(statusIcon)
		if len(routes) > 0 {
			sb.WriteString(" [Subnet: ")
			sb.WriteString(strings.Join(routes, ", "))
			sb.WriteString("]")
		}
		sb.WriteString("\n")
	}
	if !subnetFound {
		sb.WriteString("\nLưu ý: Chưa thấy thiết bị nào bật Subnet Router (192.168.1.0/24) và duyệt trong Tailscale Admin.")
	} else if onlineCount == 0 {
		sb.WriteString("\nLưu ý: Các thiết bị ở nhà hiện đang Offline.")
	}
	return strings.TrimSpace(sb.String())
}

func firstStackLines(stack string, maxLines int) string {
	lines := strings.Split(stack, "\n")
	if len(lines) > maxLines {
		lines = lines[:maxLines]
	}
	return strings.Join(lines, " | ")
}
