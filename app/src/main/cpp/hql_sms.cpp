// HeadQLink: puente JNI propio con Gearsystem (gearsystem/src, GPL v3) para Sega Master System / Game Gear / SG-1000.
// Un juego a la vez desde el hilo de SmsEngine.java: carga 100% desde RAM sin escribir ROMs en almacenamiento interno.

#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <cstdint>
#include <cstring>
#include <sstream>
#include <string>
#include <vector>

#include "gearsystem/src/GearsystemCore.h"
#include "gearsystem/src/Memory.h"
#include "gearsystem/src/MemoryRule.h"

#define TAG "hql-sms"

// Símbolo global requerido por gearsystem/src/log.h fuera de libretro.
bool g_mcp_stdio_mode = false;

namespace {

GearsystemCore* core = nullptr;
bool loaded = false;
int curW = GS_RESOLUTION_SMS_WIDTH;
int curH = GS_RESOLUTION_SMS_HEIGHT;
bool curPal = false;
uint32_t prevPad0 = 0;
uint32_t prevPad1 = 0;

uint32_t pixels[GS_RESOLUTION_MAX_WIDTH_WITH_OVERSCAN * GS_RESOLUTION_MAX_HEIGHT_WITH_OVERSCAN];
int16_t audioBuf[GS_AUDIO_BUFFER_SIZE];

const GS_Keys kSyncKeys[] = {
    Key_Up,
    Key_Down,
    Key_Left,
    Key_Right,
    Key_1,
    Key_2,
    Key_Start,
};

void syncPad(GS_Joypads pad, uint32_t now, uint32_t& prev) {
    uint32_t diff = now ^ prev;
    if (!diff) return;
    for (GS_Keys k : kSyncKeys) {
        uint32_t bit = static_cast<uint32_t>(k);
        if (diff & bit) {
            if (now & bit) core->KeyPressed(pad, k);
            else core->KeyReleased(pad, k);
        }
    }
    prev = now;
}

void updateRuntimeInfo() {
    if (!core) return;
    GS_RuntimeInfo info{};
    if (core->GetRuntimeInfo(info)) {
        if (info.screen_width > 0 && info.screen_width <= GS_RESOLUTION_MAX_WIDTH_WITH_OVERSCAN) {
            curW = info.screen_width;
        }
        if (info.screen_height > 0 && info.screen_height <= GS_RESOLUTION_MAX_HEIGHT_WITH_OVERSCAN) {
            curH = info.screen_height;
        }
        curPal = (info.region == Region_PAL);
    }
}

void releaseCore() {
    if (core) {
        delete core;
        core = nullptr;
    }
    loaded = false;
    prevPad0 = 0;
    prevPad1 = 0;
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_headqlink_unit_extended_emu_SmsEngine_nLoad(JNIEnv* env, jclass, jbyteArray rom, jbyteArray sav, jstring hint) {
    releaseCore();
    if (!rom) return env->NewStringUTF("ROM vacía");

    jsize romLen = env->GetArrayLength(rom);
    if (romLen <= 0) return env->NewStringUTF("ROM vacía");

    std::vector<u8> romData(static_cast<size_t>(romLen));
    env->GetByteArrayRegion(rom, 0, romLen, reinterpret_cast<jbyte*>(romData.data()));

    std::string hintPath = "rom.sms";
    if (hint) {
        const char* chars = env->GetStringUTFChars(hint, nullptr);
        if (chars && chars[0] != '\0') hintPath = chars;
        if (chars) env->ReleaseStringUTFChars(hint, chars);
    }

    core = new GearsystemCore();
    // Little-endian ARM uint32_t 0xAARRGGBB equivale en memoria a bytes [B, G, R, A] -> GS_PIXEL_BGRA8888.
    core->Init(GS_PIXEL_BGRA8888);

    if (!core->LoadROMFromBuffer(romData.data(), static_cast<int>(romData.size()), nullptr, hintPath.c_str())) {
        __android_log_print(ANDROID_LOG_WARN, TAG, "Gearsystem rejected ROM size=%d hint=%s", romLen, hintPath.c_str());
        releaseCore();
        return env->NewStringUTF("Gearsystem no pudo abrir esta ROM (.sms/.gg/.sg)");
    }

    if (sav) {
        jsize savLen = env->GetArrayLength(sav);
        if (savLen > 0) {
            MemoryRule* rule = core->GetMemory() ? core->GetMemory()->GetCurrentRule() : nullptr;
            if (rule && rule->PersistedRAM()) {
                std::string savBytes(static_cast<size_t>(savLen), '\0');
                env->GetByteArrayRegion(sav, 0, savLen, reinterpret_cast<jbyte*>(&savBytes[0]));
                std::istringstream in(savBytes, std::ios::in | std::ios::binary);
                rule->LoadRam(in, static_cast<s32>(savLen));
            }
        }
    }

    loaded = true;
    updateRuntimeInfo();
    __android_log_print(ANDROID_LOG_INFO, TAG, "ROM loaded %dx%d pal=%d hint=%s", curW, curH, curPal ? 1 : 0, hintPath.c_str());
    return nullptr;
}

JNIEXPORT jint JNICALL
Java_com_headqlink_unit_extended_emu_SmsEngine_nFrame(JNIEnv* env, jclass, jintArray argb, jshortArray audio, jint buttons) {
    if (!loaded || !core) return -1;

    syncPad(Joypad_1, static_cast<uint32_t>(buttons) & 0xFFu, prevPad0);
    syncPad(Joypad_2, (static_cast<uint32_t>(buttons) >> 16) & 0xFFu, prevPad1);

    int sampleCount = 0;
    core->RunToVBlank(reinterpret_cast<u8*>(pixels), audioBuf, &sampleCount, nullptr, true);
    updateRuntimeInfo();

    int count = curW * curH;
    jint* out = static_cast<jint*>(env->GetPrimitiveArrayCritical(argb, nullptr));
    if (out) {
        for (int i = 0; i < count; i++) {
            out[i] = static_cast<jint>(0xFF000000u | pixels[i]);
        }
        env->ReleasePrimitiveArrayCritical(argb, out, 0);
    }

    jsize cap = env->GetArrayLength(audio);
    int got = std::max(0, std::min(sampleCount, static_cast<int>(cap)));
    if (got > 0) {
        env->SetShortArrayRegion(audio, 0, static_cast<jsize>(got), audioBuf);
    }
    return static_cast<jint>(got);
}

JNIEXPORT jint JNICALL
Java_com_headqlink_unit_extended_emu_SmsEngine_nSize(JNIEnv*, jclass) {
    return static_cast<jint>(((curW & 0xFFFF) << 16) | (curH & 0xFFFF));
}

JNIEXPORT jboolean JNICALL
Java_com_headqlink_unit_extended_emu_SmsEngine_nPal(JNIEnv*, jclass) {
    return curPal ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_headqlink_unit_extended_emu_SmsEngine_nReset(JNIEnv*, jclass) {
    if (!loaded || !core) return;
    prevPad0 = 0;
    prevPad1 = 0;
    core->ResetROMPreservingRAM();
}

JNIEXPORT jbyteArray JNICALL
Java_com_headqlink_unit_extended_emu_SmsEngine_nUnload(JNIEnv* env, jclass) {
    if (!loaded || !core) {
        releaseCore();
        return nullptr;
    }

    std::string savBytes;
    MemoryRule* rule = core->GetMemory() ? core->GetMemory()->GetCurrentRule() : nullptr;
    if (rule && rule->PersistedRAM()) {
        std::ostringstream out(std::ios::out | std::ios::binary);
        rule->SaveRam(out);
        savBytes = out.str();
    }

    releaseCore();
    if (savBytes.empty()) return nullptr;

    jbyteArray arr = env->NewByteArray(static_cast<jsize>(savBytes.size()));
    if (arr) {
        env->SetByteArrayRegion(arr, 0, static_cast<jsize>(savBytes.size()), reinterpret_cast<const jbyte*>(savBytes.data()));
    }
    return arr;
}

JNIEXPORT jbyteArray JNICALL
Java_com_headqlink_unit_extended_emu_SmsEngine_nSaveState(JNIEnv* env, jclass) {
    if (!loaded || !core) return nullptr;
    size_t sz = 0;
    if (!core->SaveState(nullptr, sz, false) || sz == 0) return nullptr;
    std::vector<u8> buf(sz);
    if (!core->SaveState(buf.data(), sz, false) || sz == 0) return nullptr;
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(sz));
    if (arr) {
        env->SetByteArrayRegion(arr, 0, static_cast<jsize>(sz), reinterpret_cast<const jbyte*>(buf.data()));
    }
    return arr;
}

JNIEXPORT jboolean JNICALL
Java_com_headqlink_unit_extended_emu_SmsEngine_nLoadState(JNIEnv* env, jclass, jbyteArray state) {
    if (!loaded || !core || !state) return JNI_FALSE;
    jsize len = env->GetArrayLength(state);
    if (len <= 0) return JNI_FALSE;
    std::vector<u8> buf(static_cast<size_t>(len));
    env->GetByteArrayRegion(state, 0, len, reinterpret_cast<jbyte*>(buf.data()));
    return core->LoadState(buf.data(), static_cast<size_t>(len)) ? JNI_TRUE : JNI_FALSE;
}

}  // extern "C"
