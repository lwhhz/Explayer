#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <limits>
#include <memory>
#include <mutex>
#include <vector>

#include "algorithmfactory.h"
#include "essentia.h"
#include "types.h"

namespace {

constexpr int kRequiredSampleRate = 44100;
constexpr int64_t kMaxSamples = 44100LL * 480LL;  // 8 分钟，与 Kotlin 侧上限一致
constexpr const char* kLogTag = "ASMusicRhythm";

struct AnalyzerHandle {
    std::vector<float> signal;
    int sampleRate = kRequiredSampleRate;
};

std::once_flag gEssentiaInitFlag;

void ensureEssentiaInitialized() {
    std::call_once(gEssentiaInitFlag, []() {
        if (!essentia::isInitialized()) {
            essentia::init();
        }
    });
}

AnalyzerHandle* fromHandle(jlong handle) {
    return reinterpret_cast<AnalyzerHandle*>(static_cast<intptr_t>(handle));
}

void logError(const char* stage, const char* message) {
    __android_log_print(ANDROID_LOG_WARN, kLogTag, "essentia %s failed: %s", stage, message ? message : "unknown");
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_kyant_backdrop_catalog_rhythm_EssentiaRhythmBridge_nativeCreate(
    JNIEnv*,
    jclass,
    jint sampleRate,
    jint expectedSamples) {
    ensureEssentiaInitialized();
    auto* handle = new AnalyzerHandle();
    handle->sampleRate = sampleRate > 0 ? sampleRate : kRequiredSampleRate;
    if (expectedSamples > 0) {
        const size_t reserveCount = static_cast<size_t>(std::min<int64_t>(expectedSamples, kMaxSamples));
        handle->signal.reserve(reserveCount);
    }
    return static_cast<jlong>(reinterpret_cast<intptr_t>(handle));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_kyant_backdrop_catalog_rhythm_EssentiaRhythmBridge_nativeFeed(
    JNIEnv* env,
    jclass,
    jlong handle,
    jfloatArray pcm,
    jint count) {
    AnalyzerHandle* analyzer = fromHandle(handle);
    if (analyzer == nullptr || pcm == nullptr || count <= 0) {
        return JNI_FALSE;
    }
    const jsize arrayLength = env->GetArrayLength(pcm);
    if (count > arrayLength) {
        return JNI_FALSE;
    }
    if (static_cast<int64_t>(analyzer->signal.size()) + count > kMaxSamples) {
        return JNI_FALSE;
    }
    jfloat* samples = env->GetFloatArrayElements(pcm, nullptr);
    if (samples == nullptr) {
        return JNI_FALSE;
    }
    analyzer->signal.insert(analyzer->signal.end(), samples, samples + count);
    env->ReleaseFloatArrayElements(pcm, samples, JNI_ABORT);
    return JNI_TRUE;
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_kyant_backdrop_catalog_rhythm_EssentiaRhythmBridge_nativeFinish(
    JNIEnv* env,
    jclass,
    jlong handle) {
    AnalyzerHandle* analyzer = fromHandle(handle);
    if (analyzer == nullptr || analyzer->sampleRate != kRequiredSampleRate || analyzer->signal.empty()) {
        return nullptr;
    }
    try {
        ensureEssentiaInitialized();
        essentia::standard::AlgorithmFactory& factory = essentia::standard::AlgorithmFactory::instance();
        std::unique_ptr<essentia::standard::Algorithm> extractor(
            factory.create("RhythmExtractor2013", "method", "multifeature", "minTempo", 40, "maxTempo", 208));
        if (!extractor) {
            logError("create", "RhythmExtractor2013 unavailable");
            return nullptr;
        }
        essentia::Real bpm = 0.0f;
        essentia::Real confidence = 0.0f;
        std::vector<essentia::Real> ticks;
        std::vector<essentia::Real> estimates;
        std::vector<essentia::Real> bpmIntervals;

        extractor->input("signal").set(analyzer->signal);
        extractor->output("bpm").set(bpm);
        extractor->output("ticks").set(ticks);
        extractor->output("confidence").set(confidence);
        extractor->output("estimates").set(estimates);
        extractor->output("bpmIntervals").set(bpmIntervals);
        extractor->compute();

        // 立刻释放整曲 PCM，不等 Java 侧 Destroy。
        std::vector<float>().swap(analyzer->signal);

        if (!std::isfinite(bpm) || bpm <= 0.0f) {
            logError("compute", "invalid bpm");
            return nullptr;
        }
        const size_t maxTicks = static_cast<size_t>(kMaxSamples / 2);
        std::vector<jfloat> output;
        output.reserve(std::min(ticks.size(), maxTicks) + 2);
        output.push_back(static_cast<jfloat>(bpm));
        output.push_back(static_cast<jfloat>(std::isfinite(confidence) ? confidence : 0.0f));
        for (size_t i = 0; i < ticks.size() && i < maxTicks; ++i) {
            const float seconds = static_cast<float>(ticks[i]);
            if (std::isfinite(seconds) && seconds >= 0.0f) {
                output.push_back(seconds);
            }
        }
        jfloatArray result = env->NewFloatArray(static_cast<jsize>(output.size()));
        if (result == nullptr) {
            return nullptr;
        }
        env->SetFloatArrayRegion(result, 0, static_cast<jsize>(output.size()), output.data());
        return result;
    } catch (const std::exception& error) {
        logError("compute", error.what());
        return nullptr;
    } catch (...) {
        logError("compute", "unknown exception");
        return nullptr;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_kyant_backdrop_catalog_rhythm_EssentiaRhythmBridge_nativeDestroy(
    JNIEnv*,
    jclass,
    jlong handle) {
    AnalyzerHandle* analyzer = fromHandle(handle);
    delete analyzer;
}
