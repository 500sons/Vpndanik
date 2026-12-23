/* SPDX-License-Identifier: Apache-2.0
 *
 * Copyright © 2017-2022 Jason A. Donenfeld <Jason@zx2c4.com>. All Rights Reserved.
 *
 * Изменено для Danik VPN: сокеты защищаются при открытии, UAPI-сокет убран, добавлен awgReconnect.
 */

package main

// #cgo LDFLAGS: -llog
// #include <android/log.h>
// extern int danik_protect(int fd);
import "C"

import (
	"errors"
	"fmt"
	"math"
	"runtime/debug"
	"strings"
	"sync"
	"sync/atomic"
	"unsafe"

	"github.com/amnezia-vpn/amneziawg-go/v3/conn"
	"github.com/amnezia-vpn/amneziawg-go/v3/device"
	"github.com/amnezia-vpn/amneziawg-go/v3/tun"
	"golang.org/x/sys/unix"
)

type AndroidLogger struct {
	level C.int
	tag   *C.char
}

func cstring(s string) *C.char {
	b, err := unix.BytePtrFromString(s)
	if err != nil {
		b := [1]C.char{}
		return &b[0]
	}
	return (*C.char)(unsafe.Pointer(b))
}

func (l AndroidLogger) Printf(format string, args ...interface{}) {
	C.__android_log_write(l.level, l.tag, cstring(fmt.Sprintf(format, args...)))
}

// protectedBind выводит UDP-сокеты из-под VPN в момент открытия, до первого пакета.
type protectedBind struct {
	*conn.StdNetBind
	tried *atomic.Uint64
}

// Send считает все попытки отправки. В tx_bytes движка попадают только удачные, поэтому по нему
// не отличить простой от сети, которая не принимает пакеты.
func (b protectedBind) Send(buffers [][]byte, endpoint conn.Endpoint) error {
	for _, buffer := range buffers {
		b.tried.Add(uint64(len(buffer)))
	}
	return b.StdNetBind.Send(buffers, endpoint)
}

func (b protectedBind) Open(port uint16) ([]conn.ReceiveFunc, uint16, error) {
	fns, actual, err := b.StdNetBind.Open(port)
	if err != nil {
		return fns, actual, err
	}
	protected := false
	if fd, err := b.PeekLookAtSocketFd4(); err == nil && C.danik_protect(C.int(fd)) != 0 {
		protected = true
	}
	if fd, err := b.PeekLookAtSocketFd6(); err == nil && C.danik_protect(C.int(fd)) != 0 {
		protected = true
	}
	if !protected {
		b.StdNetBind.Close()
		return nil, 0, errors.New("unable to protect sockets")
	}
	return fns, actual, nil
}

var (
	tunnelsLock sync.Mutex
	tunnels     = make(map[int32]*tunnel)
)

type tunnel struct {
	*device.Device
	peers []*device.Peer
	tried *atomic.Uint64
}

func findPeers(dev *device.Device, settings string) (peers []*device.Peer) {
	for line := range strings.Lines(settings) {
		var key device.NoisePublicKey
		hex, ok := strings.CutPrefix(strings.TrimSpace(line), "public_key=")
		if ok && key.FromHex(hex) == nil {
			peers = append(peers, dev.LookupPeer(key))
		}
	}
	return peers
}

// reconnect открывает новый UDP-порт и сразу здоровается с сервером заново.
func (t *tunnel) reconnect() error {
	if err := t.IpcSet("listen_port=0\n"); err != nil {
		return err
	}
	for _, peer := range t.peers {
		// Старый ключ на новом узле может быть неизвестен. Заодно снимается пауза в 5 секунд между рукопожатиями
		peer.ExpireCurrentKeypairs()
		if err := peer.SendHandshakeInitiation(false); err != nil {
			return err
		}
	}
	return nil
}

//export awgTurnOn
func awgTurnOn(interfaceName string, tunFd int32, settings string) int32 {
	tag := cstring("AmneziaWG/" + strings.Clone(interfaceName))
	logger := &device.Logger{
		Verbosef: AndroidLogger{level: C.ANDROID_LOG_DEBUG, tag: tag}.Printf,
		Errorf:   AndroidLogger{level: C.ANDROID_LOG_ERROR, tag: tag}.Printf,
	}

	tun, name, err := tun.CreateUnmonitoredTUNFromFD(int(tunFd))
	if err != nil {
		unix.Close(int(tunFd))
		logger.Errorf("CreateUnmonitoredTUNFromFD: %v", err)
		return -1
	}

	logger.Verbosef("Attaching to interface %v", name)
	bind := protectedBind{conn.NewStdNetBind().(*conn.StdNetBind), new(atomic.Uint64)}
	device := device.NewDevice(tun, bind, logger)

	if err = device.IpcSet(settings); err != nil {
		logger.Errorf("IpcSet: %v", err)
		device.Close()
		return -2
	}
	device.DisableSomeRoamingForBrokenMobileSemantics()

	if err = device.Up(); err != nil {
		logger.Errorf("Unable to bring up device: %v", err)
		device.Close()
		return -3
	}
	logger.Verbosef("Device started")

	tunnelsLock.Lock()
	defer tunnelsLock.Unlock()
	for i := int32(0); i < math.MaxInt32; i++ {
		if _, exists := tunnels[i]; !exists {
			tunnels[i] = &tunnel{device, findPeers(device, settings), bind.tried}
			return i
		}
	}
	device.Close()
	return -4
}

//export awgTurnOff
func awgTurnOff(tunnelHandle int32) {
	tunnelsLock.Lock()
	device, ok := tunnels[tunnelHandle]
	delete(tunnels, tunnelHandle)
	tunnelsLock.Unlock()
	if ok {
		device.Close()
	}
}

// awgReconnect возвращает 0, если новое рукопожатие отправлено.
//
//export awgReconnect
func awgReconnect(tunnelHandle int32) int32 {
	tunnelsLock.Lock()
	tunnel, ok := tunnels[tunnelHandle]
	tunnelsLock.Unlock()
	if !ok || tunnel.reconnect() != nil {
		return -1
	}
	return 0
}

//export awgGetConfig
func awgGetConfig(tunnelHandle int32) *C.char {
	tunnelsLock.Lock()
	tunnel, ok := tunnels[tunnelHandle]
	tunnelsLock.Unlock()
	if !ok {
		return nil
	}
	settings, err := tunnel.IpcGet()
	if err != nil {
		return nil
	}
	return C.CString(fmt.Sprintf("%stried_bytes=%d\n", settings, tunnel.tried.Load()))
}

//export awgVersion
func awgVersion() *C.char {
	info, ok := debug.ReadBuildInfo()
	if !ok {
		return C.CString("unknown")
	}
	for _, dep := range info.Deps {
		if dep.Path == "github.com/amnezia-vpn/amneziawg-go/v3" {
			return C.CString(strings.TrimPrefix(dep.Version, "v"))
		}
	}
	return C.CString("unknown")
}

func main() {}
