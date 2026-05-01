cmake_minimum_required(VERSION 3.22.1)

project(watch_proxy_native)

set(NETGUARD_JNI_DIR
    ${CMAKE_CURRENT_LIST_DIR}/../../../../NetGuard-master/app/src/main/jni/netguard)

add_library(netguard-proxy SHARED
    ${NETGUARD_JNI_DIR}/netguard.c
    ${NETGUARD_JNI_DIR}/session.c
    ${NETGUARD_JNI_DIR}/ip.c
    ${NETGUARD_JNI_DIR}/tcp.c
    ${NETGUARD_JNI_DIR}/udp.c
    ${NETGUARD_JNI_DIR}/icmp.c
    ${NETGUARD_JNI_DIR}/tls.c
    ${NETGUARD_JNI_DIR}/dns.c
    ${NETGUARD_JNI_DIR}/dhcp.c
    ${NETGUARD_JNI_DIR}/pcap.c
    ${NETGUARD_JNI_DIR}/util.c
    native_adapter.c)

include_directories(${NETGUARD_JNI_DIR})

find_library(log-lib log)

target_link_libraries(netguard-proxy ${log-lib})
target_link_options(netguard-proxy PRIVATE "-Wl,-z,max-page-size=16384")
