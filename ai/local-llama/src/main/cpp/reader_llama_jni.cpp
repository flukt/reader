// JNI-обёртка над llama.cpp v1.2.0 (MIT) для LocalLlamaProvider.
//
// Дизайн — pull-based: Kotlin-поток сам крутит цикл генерации и между шагами
// проверяет отмену корутины; native ничего не вызывает обратно в Java.
// Хэндлы — указатели, упакованные в jlong (0 — невалидный хэндл).
//
// Потокобезопасность: все методы, кроме cancel(), вызываются последовательно
// из одного потока (Kotlin-сторона сериализует доступ Mutex'ом);
// cancel() может приходить из любого потока (атомарный флаг + abort-callback),
// но только до nativeFreeSession — после освобождения хэндл невалиден.
//
// Кодировки: вход/выход текста конвертируются UTF-8 <-> UTF-16 вручную,
// потому что JNI String — это modified UTF-8 (CESU-8), а llama.cpp оперирует
// обычным UTF-8; наивный NewStringUTF/GetStringUTFChars ломает эмодзи
// (суппланарные символы).

#include <jni.h>

#include <llama.h>

#include <atomic>
#include <cstdint>
#include <string>
#include <vector>

namespace {

// ---------------------------------------------------------------------------
// Состояние сессии генерации.
// ---------------------------------------------------------------------------
struct Session {
    llama_model* model = nullptr;        // заимствован у хэндла модели (не освобождается здесь)
    const llama_vocab* vocab = nullptr;
    llama_context* ctx = nullptr;
    llama_sampler* sampler = nullptr;
    llama_batch_ext* batch = nullptr;
    uint32_t n_ctx = 0;
    llama_pos pos = 0;                   // текущая позиция в KV-кэше
    int32_t generated = 0;               // токенов сгенерировано в текущем запросе
    int32_t max_tokens = 0;              // лимит текущего запроса
    bool prompt_done = false;            // промпт загружен в контекст
    std::atomic<bool> cancelled{false};
};

// Abort-callback llama.cpp: вызывается перед вычислениями; true — прервать.
bool abort_cb(void* data) {
    auto* session = static_cast<Session*>(data);
    return session != nullptr && session->cancelled.load(std::memory_order_relaxed);
}

void throw_state(JNIEnv* env, const std::string& message) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), message.c_str());
}

// Текст ошибки llama_process по коду возврата (см. include/llama.h).
std::string process_error(int32_t code) {
    switch (code) {
        case 1:
            return "llama.cpp: не удалось разместить батч в KV-кэше (контекст модели слишком мал)";
        case 2:
            return "llama.cpp: вычисление прервано (отмена)";
        default:
            return "llama.cpp: ошибка обработки батча (код " + std::to_string(code) + ")";
    }
}

Session* get_session(JNIEnv* env, jlong handle) {
    auto* session = reinterpret_cast<Session*>(static_cast<uintptr_t>(handle));
    if (session == nullptr) {
        throw_state(env, "llama.cpp: сессия не инициализирована");
    }
    return session;
}

// ---------------------------------------------------------------------------
// Конвертация кодировок.
// ---------------------------------------------------------------------------

// UTF-8 (llama.cpp) -> jstring (UTF-16 в Java). Супланарные символы (эмодзи)
// кодируются суррогатной парой; невалидные байты проходят как есть (graceful).
jstring utf8_to_jstring(JNIEnv* env, const char* data, size_t size) {
    std::vector<jchar> utf16;
    utf16.reserve(size); // верхняя оценка: 1 jchar на байт BMP-символа
    size_t i = 0;
    while (i < size) {
        const unsigned char c = static_cast<unsigned char>(data[i]);
        uint32_t cp;
        if (c < 0x80) {
            cp = c;
            i += 1;
        } else if ((c & 0xE0) == 0xC0 && i + 1 < size) {
            cp = ((c & 0x1Fu) << 6) | (static_cast<unsigned char>(data[i + 1]) & 0x3Fu);
            i += 2;
        } else if ((c & 0xF0) == 0xE0 && i + 2 < size) {
            cp = ((c & 0x0Fu) << 12) | ((static_cast<unsigned char>(data[i + 1]) & 0x3Fu) << 6) |
                 (static_cast<unsigned char>(data[i + 2]) & 0x3Fu);
            i += 3;
        } else if ((c & 0xF8) == 0xF0 && i + 3 < size) {
            cp = ((c & 0x07u) << 18) | ((static_cast<unsigned char>(data[i + 1]) & 0x3Fu) << 12) |
                 ((static_cast<unsigned char>(data[i + 2]) & 0x3Fu) << 6) |
                 (static_cast<unsigned char>(data[i + 3]) & 0x3Fu);
            i += 4;
        } else {
            cp = c; // невалидный префикс — пропускаем байт как есть
            i += 1;
        }
        if (cp < 0x10000) {
            utf16.push_back(static_cast<jchar>(cp));
        } else {
            cp -= 0x10000;
            utf16.push_back(static_cast<jchar>(0xD800 + (cp >> 10)));
            utf16.push_back(static_cast<jchar>(0xDC00 + (cp & 0x3FF)));
        }
    }
    return env->NewString(utf16.data(), static_cast<jsize>(utf16.size()));
}

// jstring (UTF-16) -> UTF-8 (llama.cpp). Осиротевшие суррогаты пропускаются.
std::string jstring_to_utf8(JNIEnv* env, jstring text) {
    const jchar* chars = env->GetStringChars(text, nullptr);
    if (chars == nullptr) {
        return {}; // pending exception (OutOfMemory) — вернём пустую строку
    }
    const jsize len = env->GetStringLength(text);
    std::string out;
    out.reserve(static_cast<size_t>(len));
    for (jsize i = 0; i < len;) {
        uint32_t cp = static_cast<uint32_t>(chars[i]);
        if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < len) {
            const uint32_t lo = static_cast<uint32_t>(chars[i + 1]);
            if (lo >= 0xDC00 && lo <= 0xDFFF) {
                cp = 0x10000u + ((cp - 0xD800u) << 10) + (lo - 0xDC00u);
                i += 2;
            } else {
                i += 1; // одинокий старший суррогат — пропускаем
                continue;
            }
        } else {
            i += 1;
        }
        if (cp < 0x80) {
            out.push_back(static_cast<char>(cp));
        } else if (cp < 0x800) {
            out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else if (cp < 0x10000) {
            out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else {
            out.push_back(static_cast<char>(0xF0 | (cp >> 18)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        }
    }
    env->ReleaseStringChars(text, chars);
    return out;
}

// ---------------------------------------------------------------------------
// Батчи и генерация.
// ---------------------------------------------------------------------------

// Заполняет батч токенами с последовательными позициями от pos_0;
// logits нужны только для последнего токена (паттерн из examples/simple).
void fill_batch(Session* s, const llama_token* tokens, int32_t n_tokens, llama_pos pos_0) {
    llama_batch_ext_clear(s->batch);
    for (int32_t i = 0; i < n_tokens; ++i) {
        const int32_t idx = llama_batch_ext_add_token(s->batch, 0, tokens[i]);
        const llama_pos pos = pos_0 + i;
        llama_batch_ext_set_pos(s->batch, idx, &pos);
    }
    llama_batch_ext_set_output_logits(s->batch, n_tokens - 1, true);
}

// Токен -> текст. Буфера 64 байт хватает почти всегда; при нехватке
// llama_token_to_piece возвращает -(размер), выделяем точно.
std::string token_to_piece(Session* s, llama_token token) {
    char buf[64];
    int32_t n = llama_token_to_piece(s->vocab, token, buf, static_cast<int32_t>(sizeof(buf)), 0, true);
    if (n < 0) {
        std::vector<char> big(static_cast<size_t>(-n));
        n = llama_token_to_piece(s->vocab, token, big.data(), static_cast<int32_t>(big.size()), 0, true);
        if (n < 0) {
            return {};
        }
        return std::string(big.data(), static_cast<size_t>(n));
    }
    return std::string(buf, static_cast<size_t>(n));
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_dev_reader_ai_llama_JniLlamaNative_nativeLoadModel(JNIEnv* env, jobject, jstring path) {
    const std::string path_utf8 = jstring_to_utf8(env, path);
    if (path_utf8.empty()) {
        throw_state(env, "llama.cpp: пустой путь к модели");
        return 0;
    }

    llama_model_params params = llama_model_default_params();
    params.n_gpu_layers = 0; // только CPU (GPU-оффлоад — отдельная работа)

    llama_model* model = llama_model_load_from_file(path_utf8.c_str(), params);
    if (model == nullptr) {
        throw_state(env, "llama.cpp: не удалось загрузить модель — проверьте путь к GGUF-файлу и его формат");
        return 0;
    }
    return static_cast<jlong>(reinterpret_cast<uintptr_t>(model));
}

JNIEXPORT jlong JNICALL
Java_dev_reader_ai_llama_JniLlamaNative_nativeCreateSession(JNIEnv* env, jobject, jlong model_handle,
                                                            jint context_tokens, jint threads) {
    auto* model = reinterpret_cast<llama_model*>(static_cast<uintptr_t>(model_handle));
    if (model == nullptr) {
        throw_state(env, "llama.cpp: модель не загружена");
        return 0;
    }

    llama_context_params ctx_params = llama_context_default_params();
    ctx_params.n_ctx = static_cast<uint32_t>(context_tokens);
    ctx_params.n_threads = threads;
    ctx_params.n_threads_batch = threads;
    ctx_params.no_perf = true; // счётчики производительности в проде не нужны

    llama_context* ctx = llama_init_from_model(model, ctx_params);
    if (ctx == nullptr) {
        throw_state(env, "llama.cpp: не удалось создать контекст — возможно, не хватает памяти на KV-кэш");
        return 0;
    }

    // Классическая цепочка сэмплирования (см. документацию include/llama.h):
    // top-k -> top-p -> температура -> распределение. Фиксированный seed —
    // воспроизводимость ответов ассистента на одинаковые запросы.
    llama_sampler_chain_params sparams = llama_sampler_chain_default_params();
    sparams.no_perf = true;
    llama_sampler* sampler = llama_sampler_chain_init(sparams);
    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.95f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(0.7f));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(42));

    llama_batch_ext* batch = llama_batch_ext_init(ctx);
    if (batch == nullptr) {
        llama_sampler_free(sampler);
        llama_free(ctx);
        throw_state(env, "llama.cpp: не удалось выделить батч");
        return 0;
    }

    auto* session = new Session();
    session->model = model;
    session->vocab = llama_model_get_vocab(model);
    session->ctx = ctx;
    session->sampler = sampler;
    session->batch = batch;
    session->n_ctx = static_cast<uint32_t>(context_tokens);

    // Прерывание долгих вычислений (большой промпт) через abort-callback.
    llama_set_abort_callback(ctx, abort_cb, session);

    return static_cast<jlong>(reinterpret_cast<uintptr_t>(session));
}

JNIEXPORT void JNICALL
Java_dev_reader_ai_llama_JniLlamaNative_nativePrompt(JNIEnv* env, jobject, jlong session_handle,
                                                     jstring text, jint max_tokens) {
    Session* s = get_session(env, session_handle);
    if (s == nullptr) {
        return;
    }

    // Сброс состояния предыдущего запроса: KV-кэш (последовательность 0) и сэмплер.
    // seq_rm делает сессию пригодной для повторного использования даже после
    // прерванной на середине обработки промпта генерации.
    if (llama_memory_t mem = llama_get_memory(s->ctx)) {
        llama_memory_seq_rm(mem, 0, 0, -1);
    }
    llama_sampler_reset(s->sampler);
    s->pos = 0;
    s->generated = 0;
    s->max_tokens = max_tokens;
    s->prompt_done = false;
    s->cancelled.store(false);

    const std::string prompt_utf8 = jstring_to_utf8(env, text);

    // Токенизация: первый проход — размер (отрицательный возврат), второй — токены.
    // add_special=true (BOS, если требует модель), parse_special=false — пользовательский
    // текст (включая фрагменты книги) не интерпретируем как special-токены.
    const int32_t text_len = static_cast<int32_t>(prompt_utf8.size());
    const int32_t n_needed = -llama_tokenize(s->vocab, prompt_utf8.c_str(), text_len, nullptr, 0, true, false);
    if (n_needed <= 0) {
        throw_state(env, "llama.cpp: не удалось токенизировать промпт");
        return;
    }
    if (static_cast<uint32_t>(n_needed) + 1 >= s->n_ctx) {
        throw_state(env, "llama.cpp: промпт не помещается в контекст модели (" + std::to_string(n_needed) +
                             " токенов при лимите " + std::to_string(s->n_ctx) + ")");
        return;
    }

    std::vector<llama_token> tokens(static_cast<size_t>(n_needed));
    if (llama_tokenize(s->vocab, prompt_utf8.c_str(), text_len, tokens.data(), n_needed, true, false) < 0) {
        throw_state(env, "llama.cpp: не удалось токенизировать промпт");
        return;
    }

    fill_batch(s, tokens.data(), n_needed, 0);
    int32_t rc;
    if (llama_model_has_encoder(s->model)) {
        // Encoder-decoder модель: сначала кодируем промпт энкодером,
        // затем подаём декодеру стартовый токен (паттерн из examples/simple).
        rc = llama_process(s->ctx, LLAMA_PROCESS_TYPE_ENCODE, s->batch);
        if (rc != 0) {
            throw_state(env, process_error(rc));
            return;
        }
        llama_token start = llama_model_decoder_start_token(s->model);
        if (start == LLAMA_TOKEN_NULL) {
            start = llama_vocab_bos(s->vocab);
        }
        fill_batch(s, &start, 1, 0);
        rc = llama_process(s->ctx, LLAMA_PROCESS_TYPE_DECODE, s->batch);
        if (rc != 0) {
            throw_state(env, process_error(rc));
            return;
        }
        s->pos = 1;
    } else {
        rc = llama_process(s->ctx, LLAMA_PROCESS_TYPE_DECODE, s->batch);
        if (rc != 0) {
            throw_state(env, process_error(rc));
            return;
        }
        s->pos = static_cast<llama_pos>(tokens.size());
    }
    s->prompt_done = true;
}

JNIEXPORT jstring JNICALL
Java_dev_reader_ai_llama_JniLlamaNative_nativeGenerateNext(JNIEnv* env, jobject, jlong session_handle) {
    Session* s = get_session(env, session_handle);
    if (s == nullptr) {
        return nullptr;
    }
    if (!s->prompt_done) {
        throw_state(env, "llama.cpp: промпт не подан — сначала вызовите prompt()");
        return nullptr;
    }
    // Отмена или лимит токенов — генерация завершена.
    if (s->cancelled.load(std::memory_order_relaxed) || s->generated >= s->max_tokens) {
        return nullptr;
    }

    const llama_token token = llama_sampler_sample(s->sampler, s->ctx, -1);
    if (llama_vocab_is_eog(s->vocab, token)) {
        return nullptr; // конец генерации
    }

    const std::string piece = token_to_piece(s, token);

    // Кормим сэмплированный токен обратно в контекст: logits будут готовы
    // для следующего шага. Если токен не конвертируется (пустой piece) —
    // всё равно продолжаем цикл, просто без вывода.
    fill_batch(s, &token, 1, s->pos);
    const int32_t rc = llama_process(s->ctx, LLAMA_PROCESS_TYPE_DECODE, s->batch);
    if (rc != 0) {
        throw_state(env, process_error(rc));
        return nullptr;
    }
    s->pos += 1;
    s->generated += 1;

    // Пустой piece (подавленные special-токены) — вернём пустую строку без ошибок.
    return utf8_to_jstring(env, piece.data(), piece.size());
}

JNIEXPORT void JNICALL
Java_dev_reader_ai_llama_JniLlamaNative_nativeCancel(JNIEnv*, jobject, jlong session_handle) {
    auto* s = reinterpret_cast<Session*>(static_cast<uintptr_t>(session_handle));
    if (s != nullptr) {
        // Флаг подхватит abort-callback во время вычислений и цикл Kotlin между шагами.
        s->cancelled.store(true, std::memory_order_relaxed);
    }
}

JNIEXPORT void JNICALL
Java_dev_reader_ai_llama_JniLlamaNative_nativeFreeSession(JNIEnv*, jobject, jlong session_handle) {
    auto* s = reinterpret_cast<Session*>(static_cast<uintptr_t>(session_handle));
    if (s == nullptr) {
        return;
    }
    if (s->batch != nullptr) {
        llama_batch_ext_free(s->batch);
    }
    if (s->sampler != nullptr) {
        llama_sampler_free(s->sampler);
    }
    if (s->ctx != nullptr) {
        llama_free(s->ctx);
    }
    delete s; // model/vocab заимствованы у хэндла модели
}

JNIEXPORT void JNICALL
Java_dev_reader_ai_llama_JniLlamaNative_nativeFreeModel(JNIEnv*, jobject, jlong model_handle) {
    auto* model = reinterpret_cast<llama_model*>(static_cast<uintptr_t>(model_handle));
    if (model != nullptr) {
        llama_model_free(model);
    }
}

} // extern "C"