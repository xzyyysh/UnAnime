#include <jni.h>
#include <atomic>
#include <chrono>
#include <memory>
#include <mutex>
#include <optional>
#include <string>
#include <thread>

#define DISCORDPP_IMPLEMENTATION
#include "discordpp.h"

namespace {

std::mutex gMutex;
std::shared_ptr<discordpp::Client> gClient;
std::thread gLoop;
std::atomic<bool> gRunning{false};

std::optional<std::string> toStr(JNIEnv* env, jstring value) {
    if (value == nullptr) return std::nullopt;
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

void startLoop() {
    gRunning = true;
    gLoop = std::thread([] {
        while (gRunning.load()) {
            discordpp::RunCallbacks();
            std::this_thread::sleep_for(std::chrono::milliseconds(16));
        }
    });
}

void stopLoop() {
    gRunning = false;
    if (gLoop.joinable()) gLoop.join();
}

}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_unanimetv_dc_DiscordBridge_nativeInit(JNIEnv* env, jobject, jlong clientId) {
    if (clientId <= 0) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(gMutex);
    if (gClient) return JNI_TRUE;
    auto client = std::make_shared<discordpp::Client>();
    client->SetApplicationId(static_cast<uint64_t>(clientId));
    client->SetStatusChangedCallback([](discordpp::Client::Status status,
                                        discordpp::Client::Error error,
                                        int errorDetail) {});
    client->Connect();
    gClient = client;
    startLoop();
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_unanimetv_dc_DiscordBridge_nativeUpdatePresence(
    JNIEnv* env, jobject,
    jstring name, jstring details, jstring state,
    jstring largeImage, jstring largeText,
    jstring smallImage, jstring smallText,
    jstring buttonLabel, jstring buttonUrl,
    jlong startMs, jlong endMs
) {
    std::lock_guard<std::mutex> lock(gMutex);
    if (!gClient) return;
    discordpp::Activity activity{};
    activity.SetType(discordpp::ActivityTypes::Watching);
    if (auto nameStr = toStr(env, name)) activity.SetName(*nameStr);
    if (auto detailsStr = toStr(env, details)) activity.SetDetails(*detailsStr);
    if (auto stateStr = toStr(env, state)) activity.SetState(*stateStr);
    discordpp::ActivityTimestamps timestamps{};
    if (startMs > 0) timestamps.SetStart(static_cast<uint64_t>(startMs));
    if (endMs > 0) timestamps.SetEnd(static_cast<uint64_t>(endMs));
    activity.SetTimestamps(timestamps);
    discordpp::ActivityAssets assets{};
    if (auto largeImageStr = toStr(env, largeImage)) assets.SetLargeImage(*largeImageStr);
    if (auto largeTextStr = toStr(env, largeText)) assets.SetLargeText(*largeTextStr);
    if (auto smallImageStr = toStr(env, smallImage)) assets.SetSmallImage(*smallImageStr);
    if (auto smallTextStr = toStr(env, smallText)) assets.SetSmallText(*smallTextStr);
    activity.SetAssets(assets);
    if (auto labelStr = toStr(env, buttonLabel)) {
        if (auto urlStr = toStr(env, buttonUrl)) {
            discordpp::ActivityButton button;
            button.SetLabel(*labelStr);
            button.SetUrl(*urlStr);
            activity.AddButton(button);
        }
    }
    gClient->UpdateRichPresence(activity, [](discordpp::ClientResult result) {});
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_unanimetv_dc_DiscordBridge_nativeIsAuthenticated(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(gMutex);
    if (!gClient) return JNI_FALSE;
    if (gClient->GetStatus() != discordpp::Client::Status::Ready) return JNI_FALSE;
    return gClient->GetCurrentUserV2().has_value() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_unanimetv_dc_DiscordBridge_nativeClearPresence(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(gMutex);
    if (!gClient) return;
    gClient->ClearRichPresence();
}

extern "C" JNIEXPORT void JNICALL
Java_com_unanimetv_dc_DiscordBridge_nativeShutdown(JNIEnv*, jobject) {
    stopLoop();
    std::lock_guard<std::mutex> lock(gMutex);
    if (!gClient) return;
    gClient->Disconnect();
    gClient.reset();
}
