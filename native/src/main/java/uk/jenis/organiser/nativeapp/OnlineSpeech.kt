package uk.jenis.organiser.nativeapp

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val boundary = "organiser-speech-boundary"
private const val hint = "Milk, mince, eggs, courgettes, aubergine, washing-up liquid, 2 litres, 500 grams."
private val inventedPhrases = setOf("thank you", "thanks for watching", "thank you for watching", "you", "bye")

internal val onlineSpeechAvailable get() = Household.speechKey.isNotEmpty()

internal fun speechKeyWorks(key: String): Boolean = runCatching {
    val connection = URL("https://api.groq.com/openai/v1/models").openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        connection.setRequestProperty("Authorization", "Bearer $key")
        connection.responseCode == 200
    } finally { connection.disconnect() }
}.getOrDefault(false)

internal fun prepareOnlineSpeech() {
    runCatching {
        val connection = URL("https://api.groq.com/openai/v1/models").openConnection() as HttpURLConnection
        connection.connectTimeout = 3000
        connection.readTimeout = 3000
        connection.setRequestProperty("Authorization", "Bearer ${Household.speechKey}")
        connection.inputStream.use { it.readBytes() }
    }
}

internal fun transcribeOnline(samples: ShortArray, sampleRate: Int, guide: String = hint): String? = runCatching {
    val connection = URL("https://api.groq.com/openai/v1/audio/transcriptions").openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 3000
        connection.readTimeout = 5000
        connection.doOutput = true
        connection.setRequestProperty("Authorization", "Bearer ${Household.speechKey}")
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        connection.outputStream.use { body ->
            mapOf("model" to "whisper-large-v3-turbo", "language" to "en", "response_format" to "json",
                "temperature" to "0", "prompt" to guide).forEach { (name, value) ->
                body.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
            }
            body.write(("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"speech.wav\"\r\n" +
                "Content-Type: audio/wav\r\n\r\n").toByteArray())
            body.write(wave(samples, sampleRate))
            body.write("\r\n--$boundary--\r\n".toByteArray())
        }
        check(connection.responseCode == 200)
        JSONObject(connection.inputStream.bufferedReader().use { it.readText() }).getString("text")
    } finally { connection.disconnect() }
}.getOrNull()

internal fun understandOnline(instructions: String, sentence: String): String? = runCatching {
    val connection = URL("https://api.groq.com/openai/v1/chat/completions").openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 4000
        connection.readTimeout = 10000
        connection.doOutput = true
        connection.setRequestProperty("Authorization", "Bearer ${Household.speechKey}")
        connection.setRequestProperty("Content-Type", "application/json")
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", instructions))
            .put(JSONObject().put("role", "user").put("content", sentence))
        connection.outputStream.use {
            it.write(JSONObject().put("model", "openai/gpt-oss-120b").put("temperature", 0).put("reasoning_effort", "low")
                .put("response_format", JSONObject().put("type", "json_object")).put("messages", messages).toString().toByteArray())
        }
        check(connection.responseCode == 200)
        JSONObject(connection.inputStream.bufferedReader().use { it.readText() }).getJSONArray("choices")
            .getJSONObject(0).getJSONObject("message").getString("content")
    } finally { connection.disconnect() }
}.onFailure { Log.w("OrganiserSpeech", "Couldn’t understand the sentence online", it) }.getOrNull()

internal class SpokenAudio(val samples: ByteArray, val sampleRate: Int)

internal fun speakOnline(words: String, voice: SpokenVoice): SpokenAudio? = runCatching {
    val connection = URL("https://api.groq.com/openai/v1/audio/speech").openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 4000
        connection.readTimeout = 10000
        connection.doOutput = true
        connection.setRequestProperty("Authorization", "Bearer ${Household.speechKey}")
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use {
            it.write(JSONObject().put("model", "canopylabs/orpheus-v1-english").put("voice", voice.id)
                .put("input", words).put("response_format", "wav").toString().toByteArray())
        }
        check(connection.responseCode == 200)
        val wave = connection.inputStream.use { it.readBytes() }
        val header = ByteBuffer.wrap(wave).order(ByteOrder.LITTLE_ENDIAN)
        val start = (12 until wave.size - 8).first { String(wave, it, 4, Charsets.ISO_8859_1) == "data" } + 8
        check(header.getShort(22).toInt() == 1 && header.getShort(34).toInt() == 16)
        SpokenAudio(wave.copyOfRange(start, wave.size - (wave.size - start) % 2), header.getInt(24))
    } finally { connection.disconnect() }
}.onFailure { Log.w("OrganiserSpeech", "Online voice ${voice.label} failed", it) }.getOrNull()

internal fun faithfulSpeech(words: String, voice: SpokenVoice): SpokenAudio? {
    repeat(2) {
        val audio = speakOnline(words, voice) ?: return null
        val samples = ShortArray(audio.samples.size / 2)
        ByteBuffer.wrap(audio.samples).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
        val heard = transcribeOnline(samples, audio.sampleRate) ?: return audio
        if (saysWhatWasAsked(heard, words)) return audio
        Log.w("OrganiserSpeech", "Online voice ${voice.label} said “$heard” instead of “$words”")
    }
    return null
}

internal fun saysWhatWasAsked(heard: String, asked: String): Boolean {
    val said = lettersOnly(heard)
    val wanted = lettersOnly(asked)
    if (wanted.isEmpty()) return true
    if (said.length > wanted.length * 1.6 + 6) return false
    var shared = IntArray(wanted.length + 1)
    for (letter in said) {
        val next = IntArray(wanted.length + 1)
        for (index in wanted.indices) {
            next[index + 1] = if (letter == wanted[index]) shared[index] + 1 else maxOf(shared[index + 1], next[index])
        }
        shared = next
    }
    return shared[wanted.length] >= wanted.length * 0.7
}

private fun lettersOnly(text: String) = text.lowercase().filter { it.isLetterOrDigit() }

internal fun spokenWords(transcript: String, offline: String): String {
    val words = plain(transcript)
    val count = words.split(' ').size
    val echoesHint = count >= 3 && plain(hint).contains(words)
    val farLonger = count > offline.split(' ').size * 2 + 3
    return if (words.isEmpty() || echoesHint || farLonger || (words in inventedPhrases && !offline.contains(words))) offline else words
}

private fun plain(text: String) = text.lowercase().replace(Regex("[,;]"), " and ").replace(Regex("[.!?…\"]"), " ")
    .replace(Regex("\\s+"), " ").replace(Regex("( and)+ and "), " and ").trim().removeSuffix(" and").removePrefix("and ")

private fun wave(samples: ShortArray, sampleRate: Int): ByteArray {
    val data = samples.size * 2
    val bytes = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
    bytes.put("RIFF".toByteArray()).putInt(36 + data).put("WAVEfmt ".toByteArray()).putInt(16)
        .putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
        .put("data".toByteArray()).putInt(data)
    samples.forEach { bytes.putShort(it) }
    return ByteArrayOutputStream().apply { write(bytes.array()) }.toByteArray()
}
