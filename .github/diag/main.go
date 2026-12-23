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
	"net/netip"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"time"

	"github.com/amnezia-vpn/amneziawg-go/v3/conn"
	"github.com/amnezia-vpn/amneziawg-go/v3/device"
	"github.com/amnezia-vpn/amneziawg-go/v3/tun"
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
	tunnel, stack, err := netstack.CreateNetTUN(c.addresses, c.dns, c.mtu)
	if err != nil {
		return fail("tun", err)
	}
	log := &sniffer{Device: tunnel}
	dev := device.NewDevice(log, conn.NewDefaultBind(), device.NewLogger(device.LogLevelError, name+" "))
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
	stat := func(tag string) string {
		st, _ := dev.IpcGet()
		out := tag
		for _, l := range strings.Split(st, "\n") {
			if strings.HasPrefix(l, "rx_bytes") || strings.HasPrefix(l, "tx_bytes") {
				out += " " + l
			}
		}
		return out
	}
	res := []string{"hs " + took.String(), stat("start")}
	get := func(label, network, addr, req string) {
		ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
		defer cancel()
		t := time.Now()
		c, err := stack.DialContext(ctx, network, addr)
		if err != nil {
			res = append(res, fmt.Sprintf("%s DIAL %v", label, err))
			return
		}
		defer c.Close()
		c.SetDeadline(time.Now().Add(8 * time.Second))
		c.Write([]byte(req))
		b := make([]byte, 600)
		n, err := c.Read(b)
		res = append(res, fmt.Sprintf("%s n=%d err=%v %s %.60q", label, n, err, time.Since(t).Round(time.Millisecond), string(b[:n])))
	}
	q := "\x12\x34\x01\x00\x00\x01\x00\x00\x00\x00\x00\x00\x07example\x03com\x00\x00\x01\x00\x01"
	get("dns-own", "udp4", c.dns[0].String()+":53", q)
	get("dns-1111", "udp4", "1.1.1.1:53", q)
	get("http4", "tcp4", "1.1.1.1:80", "GET /cdn-cgi/trace HTTP/1.0\r\nHost: 1.1.1.1\r\n\r\n")
	get("http6", "tcp6", "[2606:4700:4700::1111]:80", "GET /cdn-cgi/trace HTTP/1.0\r\nHost: 1.1.1.1\r\n\r\n")
	for _, h := range []string{"protonvpn.com", "example.com", "wikipedia.org"} {
		ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
		ips, err := stack.LookupContextHost(ctx, h)
		cancel()
		res = append(res, fmt.Sprintf("lookup %s %v %v", h, ips, err))
		for _, ip := range ips {
			if !strings.Contains(ip, ":") {
				get("http "+h, "tcp4", ip+":80", "GET / HTTP/1.0\r\nHost: "+h+"\r\n\r\n")
				break
			}
		}
	}
	get("agent", "tcp4", "10.2.0.1:65432", "")
	res = append(res, stat("end"))
	fmt.Printf("::notice title=packets %s::%s\n", name, strings.Join(log.lines, " ; "))
	fmt.Printf("::notice title=diag %s %s::%s\n", name, os.Getenv("TAG"), strings.Join(res, " | "))
	return true
}

type sniffer struct {
	tun.Device
	lines []string
}

func (s *sniffer) Write(bufs [][]byte, offset int) (int, error) {
	for _, b := range bufs {
		p := b[offset:]
		if len(p) >= 28 && p[0]>>4 == 4 && len(s.lines) < 40 {
			h := int(p[0]&15) * 4
			l := fmt.Sprintf("%d.%d.%d.%d p%d len%d", p[12], p[13], p[14], p[15], p[9], len(p))
			if p[9] == 6 {
				l += fmt.Sprintf(" sport%d flags%02x", int(p[h])<<8|int(p[h+1]), p[h+13])
			} else {
				l += fmt.Sprintf(" % x", p[h:min(len(p), h+12)])
			}
			s.lines = append(s.lines, l)
		} else if len(p) >= 48 && p[0]>>4 == 6 && len(s.lines) < 40 {
			s.lines = append(s.lines, fmt.Sprintf("v6 nh%d len%d % x", p[6], len(p), p[40:48]))
		}
	}
	return s.Device.Write(bufs, offset)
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
