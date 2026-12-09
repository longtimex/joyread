package com.joyread.store;

import com.joyread.module.auth.UserDevice;

import java.util.List;
import java.util.Optional;

/**
 * 在线登录设备仓储（对应 user_device 表）。
 */
public interface DeviceRepository {
    List<UserDevice> listByUser(long userId);

    Optional<UserDevice> findByDeviceId(long userId, String deviceId);

    Optional<UserDevice> findById(long id);

    void insert(UserDevice device);

    void update(UserDevice device);

    List<UserDevice> listActiveByUser(long userId);
}
