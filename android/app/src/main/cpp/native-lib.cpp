// Inicia o Node.js embutido (nodejs-mobile) e redireciona stdout/stderr para o logcat.
#include <jni.h>
#include <android/log.h>
#include <pthread.h>
#include <unistd.h>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <fcntl.h>
#include <string>
#include <vector>
#include "node.h"

static const char *TAG = "FigurinhasNode";
static int pipe_stdout[2];
static int pipe_stderr[2];
static int log_fd = -1;  // arquivo de log lido pela tela "Logs" do app

/** Escreve cada linha no logcat e no arquivo de log, com horário e origem. */
static void write_lines(int prio, const char *source, char *data) {
    char *save = nullptr;
    for (char *line = strtok_r(data, "\n", &save); line; line = strtok_r(nullptr, "\n", &save)) {
        __android_log_write(prio, TAG, line);
        if (log_fd < 0) continue;
        char stamp[32];
        time_t now = time(nullptr);
        struct tm tm_now{};
        localtime_r(&now, &tm_now);
        strftime(stamp, sizeof stamp, "%d/%m %H:%M:%S", &tm_now);
        std::string out = std::string(stamp) + " [" + source + "] " + line + "\n";
        write(log_fd, out.data(), out.size());
    }
}

static void *pump(void *arg) {
    int fd = *static_cast<int *>(arg);
    bool err = fd == pipe_stderr[0];
    char buf[4096];
    ssize_t n;
    while ((n = read(fd, buf, sizeof buf - 1)) > 0) {
        buf[n] = 0;
        write_lines(err ? ANDROID_LOG_ERROR : ANDROID_LOG_INFO, err ? "node:err" : "node", buf);
    }
    return nullptr;
}

static void redirect_output() {
    setvbuf(stdout, nullptr, _IOLBF, 0);
    setvbuf(stderr, nullptr, _IONBF, 0);
    pipe(pipe_stdout);
    pipe(pipe_stderr);
    dup2(pipe_stdout[1], STDOUT_FILENO);
    dup2(pipe_stderr[1], STDERR_FILENO);
    pthread_t t1, t2;
    pthread_create(&t1, nullptr, pump, &pipe_stdout[0]);
    pthread_create(&t2, nullptr, pump, &pipe_stderr[0]);
    pthread_detach(t1);
    pthread_detach(t2);
}

static std::string to_string(JNIEnv *env, jstring s) {
    const char *chars = env->GetStringUTFChars(s, nullptr);
    std::string out(chars);
    env->ReleaseStringUTFChars(s, chars);
    return out;
}

extern "C" JNIEXPORT jint JNICALL
Java_br_figurinhacomaudio_admin_node_NodeBridge_startNode(
        JNIEnv *env, jobject /* this */, jobjectArray arguments, jobjectArray environment, jstring logPath) {
    std::string path = to_string(env, logPath);
    log_fd = open(path.c_str(), O_WRONLY | O_APPEND | O_CREAT, 0600);

    // Variáveis de ambiente "CHAVE=valor"
    jsize envCount = env->GetArrayLength(environment);
    for (jsize i = 0; i < envCount; i++) {
        std::string kv = to_string(env, (jstring) env->GetObjectArrayElement(environment, i));
        size_t eq = kv.find('=');
        if (eq != std::string::npos) setenv(kv.substr(0, eq).c_str(), kv.substr(eq + 1).c_str(), 1);
    }

    // O Node exige que os argumentos fiquem em um bloco de memória contíguo
    jsize argc = env->GetArrayLength(arguments);
    std::vector<std::string> args;
    size_t total = 0;
    for (jsize i = 0; i < argc; i++) {
        args.push_back(to_string(env, (jstring) env->GetObjectArrayElement(arguments, i)));
        total += args.back().size() + 1;
    }
    char *buffer = static_cast<char *>(calloc(total, sizeof(char)));
    std::vector<char *> argv(argc + 1, nullptr);
    char *cursor = buffer;
    for (jsize i = 0; i < argc; i++) {
        memcpy(cursor, args[i].c_str(), args[i].size());
        argv[i] = cursor;
        cursor += args[i].size() + 1;
    }

    redirect_output();
    return jint(node::Start(argc, argv.data()));
}
