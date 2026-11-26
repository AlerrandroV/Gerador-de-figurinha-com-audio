package br.figurinhacomaudio.admin.node

/** Ponte JNI para o Node.js embutido. O Node só pode ser iniciado uma vez por processo. */
object NodeBridge {
    init {
        System.loadLibrary("node")
        System.loadLibrary("native-lib")
    }

    /** Bloqueia a thread atual até o Node encerrar. Devolve o código de saída. */
    external fun startNode(arguments: Array<String>, environment: Array<String>): Int
}
