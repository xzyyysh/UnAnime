cmake_minimum_required(VERSION 3.22.1)
project(dcbridge)

find_package(discord_partner_sdk REQUIRED CONFIG)

add_library(dcbridge SHARED dcbridge.cpp)

target_link_libraries(dcbridge
    discord_partner_sdk::discord_partner_sdk
    android
    log
)
