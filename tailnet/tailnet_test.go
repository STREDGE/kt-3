package tailnet

import (
	"context"
	"encoding/json"
	"net/http/httptest"
	"os"
	"runtime"
	"strings"
	"testing"
	"time"

	"tailscale.com/net/netns"
	"tailscale.com/tstest/integration/testcontrol"
)

// Exercise the actual tsnet registration and the bridge's JSON API offline.
func TestStartReportsLoginLocal(t *testing.T) {
	control := &testcontrol.Server{RequireAuth: true}
	control.HTTPTestServer = httptest.NewUnstartedServer(control)
	control.HTTPTestServer.Start()
	t.Cleanup(control.HTTPTestServer.Close)
	t.Setenv("TS_CONTROL_URL", control.BaseURL())

	if !strings.HasPrefix(loginURL(t), control.BaseURL()+"/auth/") {
		t.Fatal("expected a login URL from the local control server")
	}
}

// TestStartReportsLogin requires an interactive login URL from the live service.
func TestStartReportsLogin(t *testing.T) {
	if os.Getenv("KT3_TS_LIVE") == "" {
		t.Skip("set KT3_TS_LIVE=1 to talk to the real control server")
	}
	loginURL(t)
}

func loginURL(t *testing.T) string {
	t.Helper()
	// Exercise interactive login even if the build machine has tsnet credentials.
	for _, name := range []string{
		"TS_AUTHKEY", "TS_AUTH_KEY", "TS_CLIENT_ID", "TS_CLIENT_SECRET", "TS_ID_TOKEN", "TS_AUDIENCE",
	} {
		t.Setenv(name, "")
	}
	t.Setenv("TS_NO_LOGS_NO_SUPPORT", "true")
	if runtime.GOOS == "linux" {
		// The userspace test node installs no routes. As in tsnet's own tests,
		// let Linux route to the proxy, which may be on a non-default interface.
		netns.SetEnabled(false)
		t.Cleanup(func() { netns.SetEnabled(true) })
	}

	if err := Start(t.TempDir(), "kt3-test", ""); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(Stop)
	s, err := server()
	if err != nil {
		t.Fatal(err)
	}
	lc, err := s.LocalClient()
	if err != nil {
		t.Fatal(err)
	}

	ctx, cancel := context.WithTimeout(t.Context(), 30*time.Second)
	defer cancel()
	poll := time.NewTicker(500 * time.Millisecond)
	defer poll.Stop()
	for {
		var st statusJSON
		if err := json.Unmarshal([]byte(Status()), &st); err != nil {
			t.Fatal(err)
		}
		if st.AuthURL != "" {
			return st.AuthURL
		}
		if st.Running {
			t.Fatal("node unexpectedly running without interactive login")
		}
		// Check only the known refusal. Raw health messages and bridge logs
		// can contain login links and network details.
		if info, err := lc.StatusWithoutPeers(ctx); err == nil {
			for _, warning := range info.Health {
				if strings.Contains(warning, "unexpected HTTP response: 403") {
					t.Fatal("Tailscale control protocol upgrade refused (HTTP 403)")
				}
			}
		}
		select {
		case <-ctx.Done():
			t.Fatalf("no login URL after 30s (state=%s)", st.State)
		case <-poll.C:
		}
	}
}
