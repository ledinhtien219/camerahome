//go:build android

package tsnetbridge

import "tailscale.com/net/netmon"

func updateAndroidDefaultRoute(ifName, gateway string) {
	if ifName != "" {
		netmon.UpdateLastKnownDefaultRouteInterface(ifName)
	}
	if gateway != "" {
		netmon.UpdateLastKnownDefaultGateway(gateway)
	}
}
