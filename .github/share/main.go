// servercheck поднимает туннель AmneziaWG к каждому серверу тем же движком, что и
// приложение, и открывает через него сайт по IPv4 и IPv6.
//
//	go run . <папка с .conf>
package main

import (
	"encoding/base64"
	"encoding/hex"
	"fmt"
	"net/netip"
	"os"
	"path/filepath"
	"regexp"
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

func try(path string, edit func(string) string) string {
	c, err := parse(path)
	if err != nil {
		return err.Error()
	}
	tun, _, err := netstack.CreateNetTUN(c.addresses, c.dns, c.mtu)
	if err != nil {
		return err.Error()
	}
	dev := device.NewDevice(tun, conn.NewDefaultBind(), device.NewLogger(device.LogLevelSilent, ""))
	defer dev.Close()
	if err := dev.IpcSet(edit(c.uapi.String())); err != nil {
		return err.Error()
	}
	if err := dev.Up(); err != nil {
		return err.Error()
	}
	t := time.Now()
	for time.Since(t) < 11*time.Second {
		if handshake(dev) {
			return time.Since(t).Round(100 * time.Millisecond).String()
		}
		time.Sleep(50 * time.Millisecond)
	}
	return "НЕТ"
}

func handshake(dev *device.Device) bool {
	state, err := dev.IpcGet()
	return err == nil && strings.Contains(state, "last_handshake_time_sec=") &&
		!strings.Contains(state, "last_handshake_time_sec=0\n")
}

func sub(pairs ...string) func(string) string {
	return func(s string) string {
		for i := 0; i < len(pairs); i += 2 {
			s = regexp.MustCompile("(?m)^"+pairs[i]+"=.*$").ReplaceAllString(s, pairs[i]+"="+pairs[i+1])
		}
		return s
	}
}

func main() {
	path := filepath.Join(os.Args[1], "global.conf")
	same := sub()
	var out []string
	for _, v := range []struct {
		name string
		edit func(string) string
	}{
		{"как есть", same}, {"как есть 2", same}, {"jc10", sub("jc", "10")}, {"jc4 без i1", func(s string) string {
			return regexp.MustCompile("(?m)^i1=.*\n").ReplaceAllString(sub("jc", "4")(s), "")
		}},
		{"порт 2408", sub("endpoint", "162.159.192.140:2408")}, {"порт 500", sub("endpoint", "162.159.192.140:500")},
		{"порт 1701", sub("endpoint", "162.159.192.140:1701")}, {"162.159.195.10:4500", sub("endpoint", "162.159.195.10:4500")},
		{"188.114.97.10:4500", sub("endpoint", "188.114.97.10:4500")}, {"188.114.97.10:2408 jc10", sub("endpoint", "188.114.97.10:2408", "jc", "10")},
		{"как есть 3", same},
	} {
		out = append(out, v.name+": "+try(path, v.edit))
	}
	fmt.Printf("::notice title=variants %s::%s\n", os.Getenv("N"), strings.Join(out, " | "))
}
