#include <jni.h>
#include <atomic>
#include <chrono>
#include <memory>
#include <mutex>
#include <optional>
#include <string>
#include <thread>
#include <android/log.h>

#define DISCORDPP_IMPLEMENTATION
#include "discordpp.h"

#define DC_LOG_TAG "UnAnime"
#define DC_LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, DC_LOG_TAG, "[discord] " __VA_ARGS__)
#define DC_LOGW(...) __android_log_print(ANDROID_LOG_WARN, DC_LOG_TAG, "[discord] " __VA_ARGS__)

namespace {

std::mutex gMutex;
std::shared_ptr<discordpp::Client> gClient;
std::thread gLoop;
std::atomic<bool> gRunning{false};
std::atomic<bool> gPresenceOk{false};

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
    if (clientId <= 0) {
        DC_LOGW("nativeInit invalid clientId=%lld", static_cast<long long>(clientId));
        return JNI_FALSE;
    }
    std::lock_guard<std::mutex> lock(gMutex);
    if (gClient) {
        DC_LOGD("nativeInit already initialized");
        return JNI_TRUE;
    }
    auto client = std::make_shared<discordpp::Client>();
    client->SetApplicationId(static_cast<uint64_t>(clientId));
    client->SetStatusChangedCallback([](discordpp::Client::Status status,
                                        discordpp::Client::Error error,
                                        int errorDetail) {
        DC_LOGD("status=%d error=%d detail=%d",
                static_cast<int>(status), static_cast<int>(error), errorDetail);
    });
    client->AddLogCallback([](std::string message, discordpp::LoggingSeverity severity) {
        DC_LOGD("sdk[%d] %s", static_cast<int>(severity), message.c_str());
    }, discordpp::LoggingSeverity::Info);
    gClient = client;
    startLoop();
    DC_LOGD("nativeInit clientId=%lld rpc mode (no Connect)",
            static_cast<long long>(clientId));
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_unanimetv_dc_DiscordBridge_nativeUpdatePresence(
    JNIEnv* env, jobject,
    jstring name, jstring details, jstring state,
    jstring largeImage, jstring largeText,
    jstring smallImage, jstring smallText,
    jstring buttonLabel, jstring buttonUrl,
    jstring button2Label, jstring button2Url,
    jlong startMs, jlong endMs
) {
    std::lock_guard<std::mutex> lock(gMutex);
    if (!gClient) {
        DC_LOGW("updatePresence skipped: client not initialized");
        return;
    }
    discordpp::Activity activity{};
    activity.SetType(discordpp::ActivityTypes::Watching);
    if (auto nameStr = toStr(env, name)) activity.SetName(*nameStr);
    const auto detailsValue = toStr(env, details).value_or("");
    const auto stateValue = toStr(env, state).value_or("");
    if (!detailsValue.empty()) activity.SetDetails(detailsValue);
    if (!stateValue.empty()) activity.SetState(stateValue);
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
    int buttonCount = 0;
    if (auto labelStr = toStr(env, buttonLabel)) {
        if (auto urlStr = toStr(env, buttonUrl)) {
            discordpp::ActivityButton button;
            button.SetLabel(*labelStr);
            button.SetUrl(*urlStr);
            activity.AddButton(button);
            ++buttonCount;
            DC_LOGD("button1 label=%s url=%s", labelStr->c_str(), urlStr->c_str());
        }
    }
    if (auto labelStr = toStr(env, button2Label)) {
        if (auto urlStr = toStr(env, button2Url)) {
            discordpp::ActivityButton button;
            button.SetLabel(*labelStr);
            button.SetUrl(*urlStr);
            activity.AddButton(button);
            ++buttonCount;
            DC_LOGD("button2 label=%s url=%s", labelStr->c_str(), urlStr->c_str());
        }
    }
    DC_LOGD("updatePresence details=%s state=%s buttons=%d",
            detailsValue.empty() ? "-" : detailsValue.c_str(),
            stateValue.empty() ? "-" : stateValue.c_str(), buttonCount);
    gClient->UpdateRichPresence(activity, [](discordpp::ClientResult result) {
        gPresenceOk = result.Successful();
        if (result.Successful()) {
            DC_LOGD("presence updated via rpc");
        } else {
            DC_LOGW("presence failed type=%d error=%s",
                    static_cast<int>(result.Type()), result.Error().c_str());
        }
    });
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_unanimetv_dc_DiscordBridge_nativeIsAuthenticated(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(gMutex);
    if (!gClient) return JNI_FALSE;
    DC_LOGD("isAuthenticated client=1 presenceOk=%d", gPresenceOk.load() ? 1 : 0);
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_unanimetv_dc_DiscordBridge_nativeClearPresence(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(gMutex);
    if (!gClient) return;
    DC_LOGD("clear presence");
    gClient->ClearRichPresence();
}

extern "C" JNIEXPORT void JNICALL
Java_com_unanimetv_dc_DiscordBridge_nativeShutdown(JNIEnv*, jobject) {
    stopLoop();
    std::lock_guard<std::mutex> lock(gMutex);
    if (!gClient) return;
    DC_LOGD("shutdown");
    gClient->Disconnect();
    gClient.reset();
}
