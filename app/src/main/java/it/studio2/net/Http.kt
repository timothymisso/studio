package it.studio2.net

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Unico OkHttpClient condiviso dall'intera app (AI, Groq STT, gTTS).
 *
 * Un solo client = un solo connection pool e riuso dei socket HTTP/2, invece
 * di tre client separati (com'erano AiClient, GroqStt e GttsTts) che
 * moltiplicavano handshake e risorse.
 *
 * Timeout unificati ai valori più permissivi usati dall'app:
 * - connect 30s, read/write 120s (l'AI può impiegare fino a 2 minuti).
 */
object Http {

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
