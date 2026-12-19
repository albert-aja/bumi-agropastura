package com.bumi.agropastura.iot.ingest;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.Device;
import com.bumi.agropastura.iot.DeviceKeys;
import com.bumi.agropastura.mapper.DeviceMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Authenticates a device by serial + key headers. Never consults user JWTs. */
@Service
@RequiredArgsConstructor
public class DeviceAuthService {

    static final String INVALID = "invalid device credentials";
    /** Hash compared against when the serial is unknown, so both failure paths do the same work. */
    private static final String DUMMY_HASH = DeviceKeys.hash("unknown-device");

    private final DeviceMapper devices;

    public Device authenticate(String serial, String key) {
        if (serial == null || serial.isBlank() || key == null || key.isBlank()) {
            throw new DeviceAuthException(HttpStatus.UNAUTHORIZED, INVALID);
        }
        Device d = devices.selectOne(new LambdaQueryWrapper<Device>().eq(Device::getSerial, serial));
        boolean ok = DeviceKeys.matches(key, d == null ? DUMMY_HASH : d.getKeyHash());
        if (d == null || !ok) throw new DeviceAuthException(HttpStatus.UNAUTHORIZED, INVALID);
        if (!"active".equals(d.getStatus())) throw new DeviceAuthException(HttpStatus.FORBIDDEN, "device is retired");
        return d;
    }
}
