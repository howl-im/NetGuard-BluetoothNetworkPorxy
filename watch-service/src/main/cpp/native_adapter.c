#include <jni.h>

JNIEXPORT jlong JNICALL
Java_eu_faircode_netguard_ServiceSinkhole_jni_1init(
        JNIEnv *env, jobject instance, jint sdk);

JNIEXPORT void JNICALL
Java_eu_faircode_netguard_ServiceSinkhole_jni_1start(
        JNIEnv *env, jobject instance, jlong context, jint loglevel);

JNIEXPORT void JNICALL
Java_eu_faircode_netguard_ServiceSinkhole_jni_1run(
        JNIEnv *env, jobject instance, jlong context, jint tun, jboolean fwd53, jint rcode);

JNIEXPORT void JNICALL
Java_eu_faircode_netguard_ServiceSinkhole_jni_1stop(
        JNIEnv *env, jobject instance, jlong context);

JNIEXPORT void JNICALL
Java_eu_faircode_netguard_ServiceSinkhole_jni_1clear(
        JNIEnv *env, jobject instance, jlong context);

JNIEXPORT jint JNICALL
Java_eu_faircode_netguard_ServiceSinkhole_jni_1get_1mtu(JNIEnv *env, jobject instance);

JNIEXPORT jintArray JNICALL
Java_eu_faircode_netguard_ServiceSinkhole_jni_1get_1stats(
        JNIEnv *env, jobject instance, jlong context);

JNIEXPORT void JNICALL
Java_eu_faircode_netguard_ServiceSinkhole_jni_1socks5(JNIEnv *env, jobject instance,
                                                      jstring addr, jint port,
                                                      jstring username, jstring password);

JNIEXPORT void JNICALL
Java_eu_faircode_netguard_ServiceSinkhole_jni_1done(
        JNIEnv *env, jobject instance, jlong context);

JNIEXPORT jint JNICALL
Java_com_netguard_bluetooth_proxy_watch_nativebridge_NetGuardNative_nativeVersion(
        JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    return 1;
}

JNIEXPORT jlong JNICALL
Java_com_netguard_bluetooth_proxy_watch_vpn_WatchVpnService_jni_1init(
        JNIEnv *env, jobject instance, jint sdk) {
    return Java_eu_faircode_netguard_ServiceSinkhole_jni_1init(env, instance, sdk);
}

JNIEXPORT void JNICALL
Java_com_netguard_bluetooth_proxy_watch_vpn_WatchVpnService_jni_1start(
        JNIEnv *env, jobject instance, jlong context, jint loglevel) {
    Java_eu_faircode_netguard_ServiceSinkhole_jni_1start(env, instance, context, loglevel);
}

JNIEXPORT void JNICALL
Java_com_netguard_bluetooth_proxy_watch_vpn_WatchVpnService_jni_1run(
        JNIEnv *env, jobject instance, jlong context, jint tun, jboolean fwd53, jint rcode) {
    Java_eu_faircode_netguard_ServiceSinkhole_jni_1run(env, instance, context, tun, fwd53, rcode);
}

JNIEXPORT void JNICALL
Java_com_netguard_bluetooth_proxy_watch_vpn_WatchVpnService_jni_1stop(
        JNIEnv *env, jobject instance, jlong context) {
    Java_eu_faircode_netguard_ServiceSinkhole_jni_1stop(env, instance, context);
}

JNIEXPORT void JNICALL
Java_com_netguard_bluetooth_proxy_watch_vpn_WatchVpnService_jni_1clear(
        JNIEnv *env, jobject instance, jlong context) {
    Java_eu_faircode_netguard_ServiceSinkhole_jni_1clear(env, instance, context);
}

JNIEXPORT jint JNICALL
Java_com_netguard_bluetooth_proxy_watch_vpn_WatchVpnService_jni_1get_1mtu(
        JNIEnv *env, jobject instance) {
    return Java_eu_faircode_netguard_ServiceSinkhole_jni_1get_1mtu(env, instance);
}

JNIEXPORT jintArray JNICALL
Java_com_netguard_bluetooth_proxy_watch_vpn_WatchVpnService_jni_1get_1stats(
        JNIEnv *env, jobject instance, jlong context) {
    return Java_eu_faircode_netguard_ServiceSinkhole_jni_1get_1stats(env, instance, context);
}

JNIEXPORT void JNICALL
Java_com_netguard_bluetooth_proxy_watch_vpn_WatchVpnService_jni_1socks5(
        JNIEnv *env, jobject instance, jstring addr, jint port,
        jstring username, jstring password) {
    Java_eu_faircode_netguard_ServiceSinkhole_jni_1socks5(
            env, instance, addr, port, username, password);
}

JNIEXPORT void JNICALL
Java_com_netguard_bluetooth_proxy_watch_vpn_WatchVpnService_jni_1done(
        JNIEnv *env, jobject instance, jlong context) {
    Java_eu_faircode_netguard_ServiceSinkhole_jni_1done(env, instance, context);
}
