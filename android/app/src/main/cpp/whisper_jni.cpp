// Ponte Kotlin <-> whisper.cpp. Transcreve com tempo por palavra (max_len=1 + split_on_word).
#include <jni.h>
#include <atomic>
#include <deque>
#include <mutex>
#include <string>
#include <android/log.h>
#include "whisper.h"

#define TAG "LuisWhisper"

static std::atomic<bool> g_abort{false};

// ---- o que a IA esta fazendo agora (lido pela tela a cada meio segundo, sem depender do resto)
// 0 parada, 1 preparando, 2 ouvindo (codificador), 3 escrevendo, 4 terminou
static std::atomic<int> g_stage{0};
static std::atomic<int> g_prog{0};
static std::atomic<int> g_segs{0};

// ---- ultimas linhas do log interno do whisper.cpp/ggml
static std::mutex g_log_mx;
static std::deque<std::string> g_log;
static std::string g_log_cur;

static void on_log(enum ggml_log_level level, const char *text, void *) {
    if (!text) return;
    __android_log_print(level >= GGML_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR : ANDROID_LOG_INFO, TAG, "%s", text);
    std::lock_guard<std::mutex> lk(g_log_mx);
    for (const char *c = text; *c; ++c) {
        if (*c == '\n') {
            if (!g_log_cur.empty()) g_log.push_back(g_log_cur);
            g_log_cur.clear();
            while (g_log.size() > 40) g_log.pop_front();
        } else if (g_log_cur.size() < 200) {
            g_log_cur += *c;
        }
    }
}

extern "C" JNIEXPORT jint JNI_OnLoad(JavaVM *, void *) {
    whisper_log_set(on_log, nullptr);
    return JNI_VERSION_1_6;
}

static bool on_encoder_begin(struct whisper_context *, struct whisper_state *, void *) {
    g_stage.store(2);
    return !g_abort.load();
}

struct Progress {
    JNIEnv *env;
    jobject listener;
    jmethodID onProgress;
    jmethodID onSegment;
};

// Cada palavra reconhecida vai na hora para a tela (bytes UTF-8: o texto pode ter acento quebrado).
static void on_new_segment(struct whisper_context *ctx, struct whisper_state *, int n_new, void *user) {
    auto *p = static_cast<Progress *>(user);
    if (!p || !p->listener || !p->onSegment) return;
    const int n = whisper_full_n_segments(ctx);
    g_stage.store(3);
    g_segs.store(n);
    std::string text;
    for (int i = n - n_new; i < n; ++i) text += whisper_full_get_segment_text(ctx, i);
    jbyteArray arr = p->env->NewByteArray((jsize) text.size());
    p->env->SetByteArrayRegion(arr, 0, (jsize) text.size(), reinterpret_cast<const jbyte *>(text.data()));
    p->env->CallVoidMethod(p->listener, p->onSegment, (jint) n, arr);
    p->env->DeleteLocalRef(arr);
}

static void on_progress(struct whisper_context *, struct whisper_state *, int progress, void *user) {
    g_prog.store(progress);
    if (progress > 0) g_stage.store(3);
    auto *p = static_cast<Progress *>(user);
    if (p && p->listener) p->env->CallVoidMethod(p->listener, p->onProgress, (jint) progress);
}

static bool on_abort(void *) { return g_abort.load(); }

extern "C" JNIEXPORT jlong JNICALL
Java_br_com_luismedia_legendas_ai_WhisperLib_init(JNIEnv *env, jobject, jstring path) {
    const char *p = env->GetStringUTFChars(path, nullptr);
    whisper_context_params cp = whisper_context_default_params();
    cp.use_gpu = false;
    whisper_context *ctx = whisper_init_from_file_with_params(p, cp);
    env->ReleaseStringUTFChars(path, p);
    if (!ctx) __android_log_print(ANDROID_LOG_ERROR, TAG, "falha ao carregar o modelo");
    return reinterpret_cast<jlong>(ctx);
}

extern "C" JNIEXPORT void JNICALL
Java_br_com_luismedia_legendas_ai_WhisperLib_free(JNIEnv *, jobject, jlong ctx) {
    if (ctx) whisper_free(reinterpret_cast<whisper_context *>(ctx));
}

extern "C" JNIEXPORT void JNICALL
Java_br_com_luismedia_legendas_ai_WhisperLib_cancel(JNIEnv *, jobject) { g_abort.store(true); }

// Devolve UTF-8 em bytes: "t0\tt1\ttexto\n" por palavra (tempos em centesimos de segundo).
extern "C" JNIEXPORT jbyteArray JNICALL
Java_br_com_luismedia_legendas_ai_WhisperLib_transcribe(JNIEnv *env, jobject, jlong ctxPtr, jfloatArray samples,
                                                       jstring lang, jstring prompt, jint threads,
                                                       jobject listener) {
    auto *ctx = reinterpret_cast<whisper_context *>(ctxPtr);
    if (!ctx) return nullptr;
    g_abort.store(false);

    const char *language = env->GetStringUTFChars(lang, nullptr);
    const char *initial = prompt ? env->GetStringUTFChars(prompt, nullptr) : nullptr;

    whisper_full_params wp = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    wp.n_threads = threads;
    wp.language = language;
    wp.translate = false;
    wp.no_context = true;
    wp.single_segment = false;
    wp.token_timestamps = true;
    wp.max_len = 1;
    wp.split_on_word = true;
    wp.print_progress = false;
    wp.print_realtime = false;
    wp.print_special = false;
    wp.print_timestamps = false;
    wp.suppress_blank = true;
    wp.greedy.best_of = 1;
    // sem "tentar de novo com mais criatividade": em audio dificil isso multiplicava o tempo
    // (ate 6 decodificacoes do mesmo trecho) e parecia travado no celular
    wp.temperature = 0.0f;
    wp.temperature_inc = 0.0f;
    if (initial && initial[0]) wp.initial_prompt = initial;

    Progress prog{env, listener, nullptr, nullptr};
    if (listener) {
        jclass cls = env->GetObjectClass(listener);
        prog.onProgress = env->GetMethodID(cls, "onProgress", "(I)V");
        prog.onSegment = env->GetMethodID(cls, "onSegment", "(I[B)V");
        wp.progress_callback = on_progress;
        wp.progress_callback_user_data = &prog;
        wp.new_segment_callback = on_new_segment;
        wp.new_segment_callback_user_data = &prog;
    }
    wp.abort_callback = on_abort;
    wp.abort_callback_user_data = nullptr;
    wp.encoder_begin_callback = on_encoder_begin;
    wp.encoder_begin_callback_user_data = nullptr;
    if (!listener) {
        wp.progress_callback = on_progress;
        wp.progress_callback_user_data = nullptr;
    }

    jsize n = env->GetArrayLength(samples);
    jfloat *data = env->GetFloatArrayElements(samples, nullptr);
    g_prog.store(0);
    g_segs.store(0);
    g_stage.store(1);
    __android_log_print(ANDROID_LOG_INFO, TAG, "whisper_full: %d amostras, %d threads", (int) n, (int) threads);
    int rc = whisper_full(ctx, wp, data, n);
    g_stage.store(4);
    env->ReleaseFloatArrayElements(samples, data, JNI_ABORT);
    env->ReleaseStringUTFChars(lang, language);
    if (initial) env->ReleaseStringUTFChars(prompt, initial);
    if (rc != 0) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "whisper_full falhou: %d", rc);
        return nullptr;
    }

    std::string out;
    const int segs = whisper_full_n_segments(ctx);
    for (int i = 0; i < segs; ++i) {
        std::string text = whisper_full_get_segment_text(ctx, i);
        for (char &c : text) if (c == '\t' || c == '\n' || c == '\r') c = ' ';
        out += std::to_string(whisper_full_get_segment_t0(ctx, i));
        out += '\t';
        out += std::to_string(whisper_full_get_segment_t1(ctx, i));
        out += '\t';
        out += text;
        out += '\n';
    }
    jbyteArray arr = env->NewByteArray((jsize) out.size());
    env->SetByteArrayRegion(arr, 0, (jsize) out.size(), reinterpret_cast<const jbyte *>(out.data()));
    return arr;
}

extern "C" JNIEXPORT jstring JNICALL
Java_br_com_luismedia_legendas_ai_WhisperLib_status(JNIEnv *env, jobject) {
    static const char *names[] = {"parada", "preparando", "ouvindo o audio", "escrevendo", "terminou"};
    int s = g_stage.load();
    if (s < 0 || s > 4) s = 0;
    std::string out = names[s];
    if (s == 3) out += " " + std::to_string(g_prog.load()) + "% (" + std::to_string(g_segs.load()) + " palavras)";
    return env->NewStringUTF(out.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_br_com_luismedia_legendas_ai_WhisperLib_log(JNIEnv *env, jobject) {
    std::string out;
    {
        std::lock_guard<std::mutex> lk(g_log_mx);
        for (const auto &l : g_log) {
            for (char c : l) out += (c >= 32 && c < 127) ? c : '?';
            out += '\n';
        }
    }
    return env->NewStringUTF(out.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_br_com_luismedia_legendas_ai_WhisperLib_systemInfo(JNIEnv *env, jobject) {
    return env->NewStringUTF(whisper_print_system_info());
}
