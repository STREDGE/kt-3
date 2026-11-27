// Package tailnet embeds a Tailscale node (tsnet) into the game.
//
// It is compiled with gomobile into an Android library (.aar). The game
// itself only speaks plain TCP to 127.0.0.1: this package bridges local
// sockets to the tailnet, so the Kotlin side never deals with Tailscale
// internals.
//
//   - Host:   Expose(port) accepts tailnet connections on :port and pipes
//     each one to 127.0.0.1:port, where the game server listens.
//   - Client: Connect(ip, port) opens a local listener on 127.0.0.1:<free>
//     and pipes the first accepted connection to ip:port on the tailnet.
package tailnet

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/netip"
	"os"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"

	_ "tailscale.com/feature/androidbin"
	_ "tailscale.com/feature/androiddns"
	"tailscale.com/net/netmon"
	"tailscale.com/tsnet"
)

// Separate locks: tsnet calls back into getInterfaces and logf while
// Start is running, so those must never wait on mu.
var (
	mu      sync.Mutex // srv, exposed, lastErr
	startMu sync.Mutex // serialises Start/Stop
	srv     *tsnet.Server
	exposed = map[int]net.Listener{}
	lastErr string

	ifMu      sync.Mutex
	ifaceData string

	logMu    sync.Mutex
	logLines []string
)

func logf(format string, args ...any) {
	line := fmt.Sprintf(format, args...)
	logMu.Lock()
	logLines = append(logLines, line)
	if len(logLines) > 200 {
		logLines = logLines[len(logLines)-200:]
	}
	logMu.Unlock()
}

// SetInterfaces passes the device network interfaces from Java, because
// Android forbids apps from enumerating them via netlink.
//
// Format: one interface per line:
//
//	name|index|mtu|up|broadcast|loopback|pointToPoint|multicast|addr1/len,addr2/len
func SetInterfaces(data string) {
	ifMu.Lock()
	ifaceData = data
	ifMu.Unlock()
}

func init() {
	netmon.RegisterInterfaceGetter(getInterfaces)
}

func getInterfaces() ([]netmon.Interface, error) {
	ifMu.Lock()
	data := ifaceData
	ifMu.Unlock()
	if strings.TrimSpace(data) == "" {
		// Fall back to the standard library (works on desktop/tests).
		ifs, err := net.Interfaces()
		if err != nil {
			return nil, err
		}
		out := make([]netmon.Interface, 0, len(ifs))
		for i := range ifs {
			out = append(out, netmon.Interface{Interface: &ifs[i]})
		}
		return out, nil
	}
	var out []netmon.Interface
	for _, line := range strings.Split(data, "\n") {
		f := strings.Split(strings.TrimSpace(line), "|")
		if len(f) < 9 {
			continue
		}
		idx, _ := strconv.Atoi(f[1])
		mtu, _ := strconv.Atoi(f[2])
		var flags net.Flags
		if f[3] == "1" {
			flags |= net.FlagUp | net.FlagRunning
		}
		if f[4] == "1" {
			flags |= net.FlagBroadcast
		}
		if f[5] == "1" {
			flags |= net.FlagLoopback
		}
		if f[6] == "1" {
			flags |= net.FlagPointToPoint
		}
		if f[7] == "1" {
			flags |= net.FlagMulticast
		}
		ni := &net.Interface{Index: idx, MTU: mtu, Name: f[0], Flags: flags}
		var addrs []net.Addr
		for _, a := range strings.Split(f[8], ",") {
			a = strings.TrimSpace(a)
			if a == "" {
				continue
			}
			if i := strings.IndexByte(a, '%'); i >= 0 { // strip IPv6 zone
				if j := strings.IndexByte(a[i:], '/'); j >= 0 {
					a = a[:i] + a[i+j:]
				} else {
					a = a[:i]
				}
			}
			p, err := netip.ParsePrefix(a)
			if err != nil {
				continue
			}
			addrs = append(addrs, &net.IPNet{
				IP:   p.Addr().AsSlice(),
				Mask: net.CIDRMask(p.Bits(), p.Addr().BitLen()),
			})
		}
		out = append(out, netmon.Interface{Interface: ni, AltAddrs: addrs})
	}
	return out, nil
}

// Start brings the embedded node up in the background. stateDir must be a
// private, persistent app directory. authKey may be empty: an interactive
// login URL is then reported by Status().
func Start(stateDir, hostname, authKey string) error {
	startMu.Lock()
	defer startMu.Unlock()
	mu.Lock()
	running := srv != nil
	mu.Unlock()
	if running {
		return nil
	}
	os.Setenv("TS_NO_LOGS_NO_SUPPORT", "true")
	if err := os.MkdirAll(stateDir, 0o700); err != nil {
		return err
	}
	s := &tsnet.Server{
		Dir:      stateDir,
		Hostname: hostname,
		AuthKey:  authKey,
		Logf:     func(string, ...any) {},
		UserLogf: logf,
	}
	if err := s.Start(); err != nil {
		mu.Lock()
		lastErr = err.Error()
		mu.Unlock()
		return err
	}
	mu.Lock()
	srv = s
	lastErr = ""
	mu.Unlock()
	go kickLogin(s)
	return nil
}

// kickLogin asks the control server for an interactive login URL if the
// node needs one, so the UI can show it.
func kickLogin(s *tsnet.Server) {
	for i := 0; i < 60; i++ {
		lc, err := s.LocalClient()
		if err == nil {
			ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
			st, err := lc.StatusWithoutPeers(ctx)
			cancel()
			if err == nil {
				switch st.BackendState {
				case "Running", "Starting":
					return
				case "NeedsLogin":
					if st.AuthURL == "" {
						ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
						err := lc.StartLoginInteractive(ctx)
						cancel()
						if err != nil {
							logf("login: %v", err)
						}
					}
					return
				}
			}
		}
		time.Sleep(500 * time.Millisecond)
	}
}

type peerJSON struct {
	Name   string `json:"name"`
	IP     string `json:"ip"`
	OS     string `json:"os"`
	Online bool   `json:"online"`
}

type statusJSON struct {
	Running  bool       `json:"running"`
	State    string     `json:"state"`
	AuthURL  string     `json:"authUrl"`
	SelfIP   string     `json:"selfIp"`
	SelfName string     `json:"selfName"`
	Error    string     `json:"error"`
	Peers    []peerJSON `json:"peers"`
	Log      []string   `json:"log"`
}

// Status returns a JSON description of the node and its peers.
func Status() string {
	mu.Lock()
	s := srv
	out := statusJSON{Error: lastErr}
	mu.Unlock()
	logMu.Lock()
	if n := len(logLines); n > 0 {
		from := n - 5
		if from < 0 {
			from = 0
		}
		out.Log = append([]string(nil), logLines[from:]...)
	}
	logMu.Unlock()
	if s == nil {
		out.State = "Stopped"
		return marshal(out)
	}
	lc, err := s.LocalClient()
	if err != nil {
		out.State = "Starting"
		out.Error = err.Error()
		return marshal(out)
	}
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	st, err := lc.Status(ctx)
	if err != nil {
		out.State = "Starting"
		out.Error = err.Error()
		return marshal(out)
	}
	out.State = st.BackendState
	out.Running = st.BackendState == "Running"
	out.AuthURL = st.AuthURL
	for _, ip := range st.TailscaleIPs {
		if ip.Is4() {
			out.SelfIP = ip.String()
		}
	}
	if st.Self != nil {
		out.SelfName = st.Self.HostName
	}
	for _, p := range st.Peer {
		ip := ""
		for _, a := range p.TailscaleIPs {
			if a.Is4() {
				ip = a.String()
			}
		}
		if ip == "" {
			continue
		}
		out.Peers = append(out.Peers, peerJSON{Name: p.HostName, IP: ip, OS: p.OS, Online: p.Online})
	}
	sort.Slice(out.Peers, func(i, j int) bool {
		if out.Peers[i].Online != out.Peers[j].Online {
			return out.Peers[i].Online
		}
		return out.Peers[i].Name < out.Peers[j].Name
	})
	return marshal(out)
}

func marshal(v any) string {
	b, _ := json.Marshal(v)
	return string(b)
}

func server() (*tsnet.Server, error) {
	mu.Lock()
	defer mu.Unlock()
	if srv == nil {
		return nil, errors.New("tailscale is not started")
	}
	return srv, nil
}

// Expose accepts tailnet TCP connections on port and forwards them to the
// game server at 127.0.0.1:port.
func Expose(port int) error {
	s, err := server()
	if err != nil {
		return err
	}
	mu.Lock()
	if _, ok := exposed[port]; ok {
		mu.Unlock()
		return nil
	}
	mu.Unlock()
	ln, err := s.Listen("tcp", fmt.Sprintf(":%d", port))
	if err != nil {
		return err
	}
	mu.Lock()
	exposed[port] = ln
	mu.Unlock()
	go func() {
		for {
			c, err := ln.Accept()
			if err != nil {
				return
			}
			go func() {
				l, err := net.DialTimeout("tcp", fmt.Sprintf("127.0.0.1:%d", port), 5*time.Second)
				if err != nil {
					c.Close()
					return
				}
				pipe(c, l)
			}()
		}
	}()
	return nil
}

// Unexpose stops forwarding the given port.
func Unexpose(port int) {
	mu.Lock()
	ln := exposed[port]
	delete(exposed, port)
	mu.Unlock()
	if ln != nil {
		ln.Close()
	}
}

// Connect dials ip:port over the tailnet and returns a local port on
// 127.0.0.1 that the game can connect to. The local listener accepts a
// single connection and closes after 30 seconds if unused.
func Connect(ip string, port int) (int, error) {
	s, err := server()
	if err != nil {
		return 0, err
	}
	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	remote, err := s.Dial(ctx, "tcp", net.JoinHostPort(ip, strconv.Itoa(port)))
	cancel()
	if err != nil {
		return 0, err
	}
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		remote.Close()
		return 0, err
	}
	go func() {
		defer ln.Close()
		ln.(*net.TCPListener).SetDeadline(time.Now().Add(30 * time.Second))
		c, err := ln.Accept()
		if err != nil {
			remote.Close()
			return
		}
		pipe(c, remote)
	}()
	return ln.Addr().(*net.TCPAddr).Port, nil
}

func pipe(a, b net.Conn) {
	if t, ok := a.(*net.TCPConn); ok {
		t.SetNoDelay(true)
	}
	if t, ok := b.(*net.TCPConn); ok {
		t.SetNoDelay(true)
	}
	var once sync.Once
	closeBoth := func() { a.Close(); b.Close() }
	go func() { io.Copy(a, b); once.Do(closeBoth) }()
	io.Copy(b, a)
	once.Do(closeBoth)
}

// Logout removes this device from the tailnet and stops the node.
func Logout() error {
	s, err := server()
	if err != nil {
		return err
	}
	if lc, err := s.LocalClient(); err == nil {
		ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
		lc.Logout(ctx)
		cancel()
	}
	Stop()
	return nil
}

// Stop shuts the node down. It can be started again with Start.
func Stop() {
	startMu.Lock()
	defer startMu.Unlock()
	mu.Lock()
	s := srv
	srv = nil
	for p, ln := range exposed {
		ln.Close()
		delete(exposed, p)
	}
	mu.Unlock()
	if s != nil {
		s.Close()
	}
}
