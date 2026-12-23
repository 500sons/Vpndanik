// servercheck поднимает туннель AmneziaWG к каждому серверу тем же движком, что и
// приложение, и открывает через него сайт по IPv4 и IPv6.
//
//	go run . <папка с .conf>
package main

import (
	"context"
	"encoding/base64"
	"encoding/hex"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/netip"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"time"

	"github.com/amnezia-vpn/amneziawg-go/v3/conn"
	"github.com/amnezia-vpn/amneziawg-go/v3/device"
	"github.com/amnezia-vpn/amneziawg-go/v3/tun/netstack"
)

type config struct {
	uapi      strings.Builder
	addresses []netip.Addr
	dns       []netip.Addr
	mtu       int
}

func hexKey(value string) string {
	raw, err := base64.StdEncoding.DecodeString(value)
	if err != nil {
		return ""
	}
	return hex.EncodeToString(raw)
}

func list(value string) (out []string) {
	for _, item := range strings.Split(value, ",") {
		if item = strings.TrimSpace(item); item != "" {
			out = append(out, item)
		}
	}
	return
}

func parse(path string) (*config, error) {
	data, err := os.ReadFile(path)
	if err != nil {
		return nil, err
	}
	c := &config{mtu: 1280}
	for _, line := range strings.Split(string(data), "\n") {
		name, value, ok := strings.Cut(line, "=")
		if !ok {
			continue
		}
		name, value = strings.ToLower(strings.TrimSpace(name)), strings.TrimSpace(value)
		switch name {
		case "privatekey":
			fmt.Fprintf(&c.uapi, "private_key=%s\n", hexKey(value))
		case "address":
			for _, a := range list(value) {
				host, _, _ := strings.Cut(a, "/")
				c.addresses = append(c.addresses, netip.MustParseAddr(host))
			}
		case "dns":
			for _, a := range list(value) {
				c.dns = append(c.dns, netip.MustParseAddr(a))
			}
		case "mtu":
			c.mtu, _ = strconv.Atoi(value)
		case "publickey":
			fmt.Fprintf(&c.uapi, "public_key=%s\n", hexKey(value))
		case "presharedkey":
			fmt.Fprintf(&c.uapi, "preshared_key=%s\n", hexKey(value))
		case "endpoint":
			fmt.Fprintf(&c.uapi, "endpoint=%s\n", value)
		case "persistentkeepalive":
			fmt.Fprintf(&c.uapi, "persistent_keepalive_interval=%s\n", value)
		case "allowedips":
			for _, a := range list(value) {
				fmt.Fprintf(&c.uapi, "allowed_ip=%s\n", a)
			}
		default: // jc, jmin, jmax, s1-s4, h1-h4, i1-i5
			fmt.Fprintf(&c.uapi, "%s=%s\n", name, value)
		}
	}
	// Без keepalive движок ждёт первых данных и не начинает рукопожатие
	if !strings.Contains(c.uapi.String(), "persistent_keepalive_interval=") {
		c.uapi.WriteString("persistent_keepalive_interval=25\n")
	}
	return c, nil
}

func trace(stack *netstack.Net, network string) (string, error) {
	client := http.Client{
		Timeout: 15 * time.Second,
		Transport: &http.Transport{
			DisableKeepAlives: true,
			DialContext: func(ctx context.Context, _, address string) (net.Conn, error) {
				return stack.DialContext(ctx, network, address)
			},
		},
	}
	res, err := client.Get("https://www.cloudflare.com/cdn-cgi/trace")
	if err != nil {
		return "", err
	}
	defer res.Body.Close()
	body, err := io.ReadAll(res.Body)
	if err != nil {
		return "", err
	}
	var out []string
	for _, line := range strings.Split(string(body), "\n") {
		for _, want := range []string{"ip=", "loc=", "colo=", "warp="} {
			if strings.HasPrefix(line, want) {
				out = append(out, line)
			}
		}
	}
	return strings.Join(out, " "), nil
}

func check(path string) bool {
	name := strings.TrimSuffix(filepath.Base(path), ".conf")
	fail := func(stage string, err error) bool {
		fmt.Printf("::warning title=Сервер %s::%s: %v\n", name, stage, err)
		return false
	}
	c, err := parse(path)
	if err != nil {
		return fail("конфиг", err)
	}
	tun, stack, err := netstack.CreateNetTUN(c.addresses, c.dns, c.mtu)
	if err != nil {
		return fail("tun", err)
	}
	dev := device.NewDevice(tun, conn.NewDefaultBind(), device.NewLogger(device.LogLevelError, name+" "))
	defer dev.Close()
	if err := dev.IpcSet(c.uapi.String()); err != nil {
		return fail("параметры AmneziaWG", err)
	}
	if err := dev.Up(); err != nil {
		return fail("запуск", err)
	}
	start := time.Now()
	for !handshake(dev) {
		if time.Since(start) > 25*time.Second {
			return fail("рукопожатие", fmt.Errorf("сервер не ответил за 25 секунд"))
		}
		time.Sleep(100 * time.Millisecond)
	}
	took := time.Since(start).Round(time.Millisecond)
	v4, err := trace(stack, "tcp4")
	if err != nil {
		return fail("интернет через IPv4", err)
	}
	v6, err := trace(stack, "tcp6")
	if err != nil {
		v6 = "нет (" + err.Error() + ")"
	}
	fmt.Printf("::notice title=Сервер %s работает::рукопожатие %s | IPv4: %s | IPv6: %s\n", name, took, v4, v6)
	return true
}

func handshake(dev *device.Device) bool {
	state, err := dev.IpcGet()
	return err == nil && strings.Contains(state, "last_handshake_time_sec=") &&
		!strings.Contains(state, "last_handshake_time_sec=0\n")
}

func main() {
	files, _ := filepath.Glob(filepath.Join(os.Args[1], "*.conf"))
	ok := len(files) > 0
	for _, f := range files {
		ok = check(f) && ok
	}
	if !ok {
		os.Exit(1)
	}
}
