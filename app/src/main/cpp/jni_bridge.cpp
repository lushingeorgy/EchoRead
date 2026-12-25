// JNI bridge: exposes the C++ PlayerController to the Kotlin layer.
// All functions take a `long handle` returned by nativeInit().
#include <jni.h>

#include <string>

#include "echoread/message.h"
#include "echoread/chat_screen_parser.h"
#include "echoread/message_queue.h"
#include "echoread/player_controller.h"

namespace {

// The queue and the controller live together; the controller holds a
// reference to the queue, so both must share a lifetime.
struct NativeHandle {
    echoread::MessageQueue queue;
    echoread::PlayerController controller;
    NativeHandle() : controller(queue) {}
};

echoread::PlayerController* ctrl(JNIEnv* env, jlong handle) {
    auto* h = reinterpret_cast<NativeHandle*>(handle);
    if (!h) {
        env->ThrowNew(env->FindClass("IllegalArgumentException"), "null native handle");
        return nullptr;
    }
    return &h->controller;
}

std::string j2s(JNIEnv* env, jstring s) {
    if (!s) return "";
    // Decode UTF-16 (GetStringChars) into real UTF-8. GetStringUTFChars
    // would use modified UTF-8 (surrogate-pair encoding for supplementary
    // chars), which would defeat emoji detection in the text processor.
    const jchar* chars = env->GetStringChars(s, nullptr);
    if (!chars) return "";
    const jsize len = env->GetStringLength(s);
    std::string out;
    out.reserve(static_cast<size_t>(len) + 8);
    for (jsize i = 0; i < len; i++) {
        uint32_t cp = static_cast<uint32_t>(chars[i]);
        if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < len) {
            uint32_t lo = static_cast<uint32_t>(chars[i + 1]);
            if (lo >= 0xDC00 && lo <= 0xDFFF) {
                cp = 0x10000 + ((cp - 0xD800) << 10) + (lo - 0xDC00);
                i++;
            } else {
                cp = 0xFFFD;  // lone high surrogate
            }
        } else if (cp >= 0xD800 && cp <= 0xDFFF) {
            cp = 0xFFFD;  // lone low surrogate
        }
        if (cp < 0x80) {
            out += static_cast<char>(cp);
        } else if (cp < 0x800) {
            out += static_cast<char>(0xC0 | (cp >> 6));
            out += static_cast<char>(0x80 | (cp & 0x3F));
        } else if (cp < 0x10000) {
            out += static_cast<char>(0xE0 | (cp >> 12));
            out += static_cast<char>(0x80 | ((cp >> 6) & 0x3F));
            out += static_cast<char>(0x80 | (cp & 0x3F));
        } else {
            out += static_cast<char>(0xF0 | (cp >> 18));
            out += static_cast<char>(0x80 | ((cp >> 12) & 0x3F));
            out += static_cast<char>(0x80 | ((cp >> 6) & 0x3F));
            out += static_cast<char>(0x80 | (cp & 0x3F));
        }
    }
    env->ReleaseStringChars(s, chars);
    return out;
}

std::string json_escape(const std::string& in) {
    std::string out;
    out.reserve(in.size() + 8);
    for (char c : in) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (static_cast<unsigned char>(c) < 0x20) {
                    char buf[8];
                    snprintf(buf, sizeof(buf), "\\u%04x", c);
                    out += buf;
                } else {
                    out += c;
                }
        }
    }
    return out;
}

std::string event_to_json(const echoread::PlayEvent& ev) {
    std::string out = "{\"type\":\"";
    out += (ev.kind == echoread::PlayEvent::Kind::Speak) ? "speak" : "done";
    out += '"';
    if (ev.kind == echoread::PlayEvent::Kind::Speak) {
        out += ",\"text\":\"";
        out += json_escape(ev.text);
        out += '"';
    }
    out += ",\"messageId\":" + std::to_string(ev.message_id);
    out += ",\"sentence\":" + std::to_string(ev.sentence_index);
    out += ",\"sentenceCount\":" + std::to_string(ev.sentence_count);
    out += ",\"position\":" + std::to_string(ev.playlist_position);
    out += ",\"size\":" + std::to_string(ev.playlist_size);
    out += "}";
    return out;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_echoread_app_NativeBridge_nativeInit(JNIEnv*, jobject) {
    return reinterpret_cast<jlong>(new NativeHandle());
}

JNIEXPORT void JNICALL
Java_com_echoread_app_NativeBridge_nativeDestroy(JNIEnv*, jobject, jlong handle) {
    delete reinterpret_cast<NativeHandle*>(handle);
}

JNIEXPORT jlong JNICALL
Java_com_echoread_app_NativeBridge_nativeEnqueue(JNIEnv* env, jobject, jlong handle,
                                                 jlong id, jstring app, jstring appName,
                                                 jstring sender, jstring text,
                                                 jboolean read, jlong ts) {
    auto* c = ctrl(env, handle);
    if (!c) return 0;
    echoread::Message m;
    m.id = static_cast<long long>(id);
    m.app = j2s(env, app);
    m.appName = j2s(env, appName);
    m.sender = j2s(env, sender);
    m.text = j2s(env, text);
    m.read = (read == JNI_TRUE);
    m.timestamp = static_cast<long long>(ts);
    return static_cast<jlong>(c->enqueue(m));
}

JNIEXPORT jboolean JNICALL
Java_com_echoread_app_NativeBridge_nativePlayMessage(JNIEnv* env, jobject, jlong handle,
                                                     jlong id) {
    auto* c = ctrl(env, handle);
    return c ? (c->play_message(static_cast<long long>(id)) ? JNI_TRUE : JNI_FALSE)
             : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_echoread_app_NativeBridge_nativeReadFrom(JNIEnv* env, jobject, jlong handle,
                                                  jlong id, jstring app) {
    auto* c = ctrl(env, handle);
    return c ? (c->read_from(static_cast<long long>(id), j2s(env, app)) ? JNI_TRUE : JNI_FALSE)
             : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_echoread_app_NativeBridge_nativePause(JNIEnv* env, jobject, jlong handle) {
    auto* c = ctrl(env, handle);
    return c ? (c->pause() ? JNI_TRUE : JNI_FALSE) : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_echoread_app_NativeBridge_nativeResume(JNIEnv* env, jobject, jlong handle) {
    auto* c = ctrl(env, handle);
    return c ? (c->resume() ? JNI_TRUE : JNI_FALSE) : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_echoread_app_NativeBridge_nativeStop(JNIEnv* env, jobject, jlong handle) {
    auto* c = ctrl(env, handle);
    return c ? (c->stop() ? JNI_TRUE : JNI_FALSE) : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_echoread_app_NativeBridge_nativeSkipSentence(JNIEnv* env, jobject, jlong handle,
                                                      jint direction) {
    auto* c = ctrl(env, handle);
    return c ? (c->skip_sentence(direction) ? JNI_TRUE : JNI_FALSE) : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_echoread_app_NativeBridge_nativeSkipMessage(JNIEnv* env, jobject, jlong handle,
                                                     jint direction) {
    auto* c = ctrl(env, handle);
    return c ? (c->skip_message(direction) ? JNI_TRUE : JNI_FALSE) : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_echoread_app_NativeBridge_nativeSetSpeed(JNIEnv* env, jobject, jlong handle,
                                                  jfloat speed) {
    auto* c = ctrl(env, handle);
    if (c) c->set_speed(speed);
}

JNIEXPORT void JNICALL
Java_com_echoread_app_NativeBridge_nativeSetVoice(JNIEnv* env, jobject, jlong handle,
                                                  jstring voice) {
    auto* c = ctrl(env, handle);
    if (c) c->set_voice(j2s(env, voice));
}

JNIEXPORT void JNICALL
Java_com_echoread_app_NativeBridge_nativeOnChunkDone(JNIEnv* env, jobject, jlong handle) {
    auto* c = ctrl(env, handle);
    if (c) c->on_chunk_done();
}

JNIEXPORT void JNICALL
Java_com_echoread_app_NativeBridge_nativeClearQueue(JNIEnv* env, jobject, jlong handle) {
    auto* c = ctrl(env, handle);
    if (c) c->clear_queue();
}

JNIEXPORT jboolean JNICALL
Java_com_echoread_app_NativeBridge_nativeMarkRead(JNIEnv* env, jobject, jlong handle,
                                                  jlong id) {
    auto* c = ctrl(env, handle);
    return c ? (c->mark_read_now(static_cast<long long>(id)) ? JNI_TRUE : JNI_FALSE)
             : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_echoread_app_NativeBridge_nativeTakeReadUpdates(JNIEnv* env, jobject, jlong handle) {
    auto* c = ctrl(env, handle);
    if (!c) return nullptr;
    auto ids = c->take_read_log();
    if (ids.empty()) return nullptr;
    std::string out = "[";
    for (size_t i = 0; i < ids.size(); i++) {
        if (i) out += ",";
        out += std::to_string(ids[i]);
    }
    out += "]";
    return env->NewStringUTF(out.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_echoread_app_NativeBridge_nativeTakeEvent(JNIEnv* env, jobject, jlong handle) {
    auto* c = ctrl(env, handle);
    if (!c) return nullptr;
    echoread::PlayEvent ev;
    if (!c->take_event(ev)) return nullptr;
    return env->NewStringUTF(event_to_json(ev).c_str());
}

JNIEXPORT jstring JNICALL
Java_com_echoread_app_NativeBridge_nativeStateJson(JNIEnv* env, jobject, jlong handle) {
    auto* c = ctrl(env, handle);
    if (!c) return nullptr;
    return env->NewStringUTF(c->state_json().c_str());
}

JNIEXPORT jlong JNICALL
Java_com_echoread_app_NativeBridge_nativeQueuedCount(JNIEnv* env, jobject, jlong handle) {
    auto* c = ctrl(env, handle);
    return c ? static_cast<jlong>(c->queued_count()) : 0;
}

// spec §4.1 / §5.1: parse a captured chat screen into ordered messages
// (oldest visible first). senders / texts / timestampLabels are parallel
// string arrays, one entry per captured cell; entries (and whole arrays)
// may be null. timestamps is an optional parallel long array (unix seconds,
// 0 when unknown) and may be null.
// Returns a JSON array [{"sender":..,"text":..,"timestamp":..}] for the
// player queue, or null when the screen holds no readable messages.
JNIEXPORT jstring JNICALL
Java_com_echoread_app_NativeBridge_nativeParseChatScreen(JNIEnv* env, jobject,
                                                         jstring app, jstring appName,
                                                         jobjectArray senders,
                                                         jobjectArray texts,
                                                         jobjectArray timestampLabels,
                                                         jlongArray timestamps) {
    auto cell_string = [&](jobjectArray arr, jsize i) -> std::string {
        if (!arr || i >= env->GetArrayLength(arr)) return "";
        auto o = env->GetObjectArrayElement(arr, i);
        if (!o) return "";
        std::string s = j2s(env, static_cast<jstring>(o));
        env->DeleteLocalRef(o);
        return s;
    };

    std::vector<jlong> tsv;
    if (timestamps) {
        const jsize tn = env->GetArrayLength(timestamps);
        tsv.assign(static_cast<size_t>(tn), 0);
        if (tn > 0) env->GetLongArrayRegion(timestamps, 0, tn, tsv.data());
    }

    const jsize n = texts ? env->GetArrayLength(texts) : 0;
    std::vector<echoread::ChatCell> cells;
    cells.reserve(static_cast<size_t>(n));
    for (jsize i = 0; i < n; i++) {
        echoread::ChatCell cell;
        cell.sender = cell_string(senders, i);
        cell.text = cell_string(texts, i);
        cell.timestamp_label = cell_string(timestampLabels, i);
        if (static_cast<size_t>(i) < tsv.size()) cell.timestamp = tsv[static_cast<size_t>(i)];
        cells.push_back(std::move(cell));
    }

    auto msgs = echoread::parse_chat_screen(cells, j2s(env, app), j2s(env, appName));
    if (msgs.empty()) return nullptr;
    std::string out = "[";
    for (size_t i = 0; i < msgs.size(); i++) {
        if (i) out += ",";
        out += "{\"sender\":\"" + json_escape(msgs[i].sender)
             + "\",\"text\":\"" + json_escape(msgs[i].text)
             + "\",\"timestamp\":" + std::to_string(msgs[i].timestamp) + "}";
    }
    out += "]";
    return env->NewStringUTF(out.c_str());
}

} // extern "C"
