package tailnet

import (
	"encoding/json"
	"os"
	"testing"
	"time"
)

// TestStartReportsLogin brings a node up without credentials and expects the
// control server to hand back an interactive login URL.
func TestStartReportsLogin(t *testing.T) {
	if os.Getenv("KT3_TS_LIVE") == "" {
		t.Skip("set KT3_TS_LIVE=1 to talk to the real control server")
	}
	dir := t.TempDir()
	if err := Start(dir, "kt3-test", ""); err != nil {
		t.Fatal(err)
	}
	defer Stop()
	var st statusJSON
	for i := 0; i < 60; i++ {
		json.Unmarshal([]byte(Status()), &st)
		if st.AuthURL != "" || st.Running {
			break
		}
		time.Sleep(500 * time.Millisecond)
	}
	t.Logf("state=%s url=%s err=%s log=%v", st.State, st.AuthURL, st.Error, st.Log)
	if st.AuthURL == "" {
		t.Fatalf("no login URL: %+v", st)
	}
}
