// Inicia o Node.js embutido (nodejs-mobile) e redireciona stdout/stderr para o logcat.
#include <jni.h>
#include <android/log.h>
#include <pthread.h>
#include <unistd.h>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>
#include "node.h"

static const char *TAG = "FigurinhasNode";
static int pipe_stdout[2];
static int pipe_stderr[2];

static void *pump(void *arg) {
    int fd = *static_cast<int *>(arg);
    int prio = fd == pipe_stderr[0] ? ANDROID_LOG_ERROR : ANDROID_LOG_INFO;
    char buf[2048];
    ssize_t n;
    while ((n = read(fd, buf, sizeof buf - 1)) > 0) {
        if (buf[n - 1] == '\n') --n;
        buf[n] = 0;
        __android_log_write(prio, TAG, buf);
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
        JNIEnv *env, jobject /* this */, jobjectArray arguments, jobjectArray environment) {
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
