package org.amnezia.awg;

import androidx.annotation.Keep;

/** Выводит сокет из-под VPN. Вызывается из нативного кода при открытии UDP-сокетов туннеля. */
@Keep
public interface SocketProtector {
    @Keep
    boolean protect(int fd);
}
