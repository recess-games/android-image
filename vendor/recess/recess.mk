# What Recess adds to Android, besides our forks. Inherited by device/waydroid/waydroid/device.mk
# (patches/device/waydroid/waydroid/). What can't be in the image is added by
# `recess android setup`: Google's PCS APK and its two jars, and the user's adb key if there is one.

# Bumped whenever something here or in the forks changes in a way Recess has to know about.
PRODUCT_SYSTEM_PROPERTIES += \
    ro.recess.image=2

# Starts the stand-in (config_deviceSpecificSystemServices), how soon Android is idle, and the
# default settings.
DEVICE_PACKAGE_OVERLAYS += $(LOCAL_PATH)/overlay

# The stand-in, on system_server's classpath
PRODUCT_PACKAGES += recess-standin
PRODUCT_SYSTEM_SERVER_JARS_EXTRA += platform:recess-standin

# The Battlestar permissions. Also keeps the setup wizards out: see Android.bp.
PRODUCT_PACKAGES += RecessPermissions

PRODUCT_COPY_FILES += \
    $(LOCAL_PATH)/etc/init/recess.rc:$(TARGET_COPY_OUT_SYSTEM)/etc/init/recess.rc \
    $(LOCAL_PATH)/etc/permissions/privapp-permissions-recess-pcs.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/privapp-permissions-recess-pcs.xml \
    $(LOCAL_PATH)/etc/permissions/recess-kiwi-libraries.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/recess-kiwi-libraries.xml \
    $(LOCAL_PATH)/etc/permissions/recess-pc-features.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/permissions/recess-pc-features.xml \
    $(LOCAL_PATH)/etc/sysconfig/recess-pcs-sysconfig.xml:$(TARGET_COPY_OUT_SYSTEM)/etc/sysconfig/recess-pcs-sysconfig.xml

# PCS reaches Recess over TCP, not vsock. The ports are the official ones: the same values are in
# Recess's constants.py.
PRODUCT_ODM_PROPERTIES += \
    ro.boot.pcs.use_vsock=false \
    ro.boot.pcs.recvport=50050 \
    ro.boot.pcs.sendport=50051

# adb over the container network, for debugging: Recess itself uses the stand-in (HostLink). The
# user's key, if there is one, is trusted through /adb_keys (recess setup).
PRODUCT_ODM_PROPERTIES += \
    service.adb.tcp.port=5555 \
    persist.adb.tcp.port=5555 \
    persist.sys.usb.config=adb

# Each game in its own window, dialogs included. No lock screen: launches fail behind it. No
# warnings at launch that a game targets an old Android or ships 32-bit code.
PRODUCT_ODM_PROPERTIES += \
    persist.waydroid.multi_windows=false \
    persist.waydroid.suspend=false \
    ro.lockscreen.disable.default=true \
    debug.wm.disable_deprecated_abi_dialog=true \
    debug.wm.disable_deprecated_target_sdk_dialog=true
