package app.localassistant

object Config {
    // Indian-English small model (~36 MB). Other models: https://alphacephei.com/vosk/models
    // To switch, change MODEL_NAME to another *small* model's folder name (same as its zip name).
    const val MODEL_NAME = "vosk-model-small-en-in-0.4"
    const val MODEL_URL = "https://alphacephei.com/vosk/models/$MODEL_NAME.zip"

    // Words the always-on listener looks for. "phone" must be the key word.
    const val WAKE_GRAMMAR = "[\"hey phone\", \"okay phone\", \"[unk]\"]"
    const val SAMPLE_RATE = 16000

    const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0"
}
