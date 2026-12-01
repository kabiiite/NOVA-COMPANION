package com.nova.companion

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private lateinit var prefs: SharedPreferences
    private var tts: TextToSpeech? = null
    private var recognizer: SpeechRecognizer? = null
    private val history = JSONArray()
    private var log: TextView? = null
    private var scroll: ScrollView? = null
    private var talkBtn: Button? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("companion", MODE_PRIVATE)
        tts = TextToSpeech(this, this)
        if (prefs.getString("name", null) == null) showSetup() else showChat()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.getDefault()
            applyVoice()
        }
    }

    private fun isFemale() = prefs.getString("gender", "female") == "female"

    private fun applyVoice() {
        val t = tts ?: return
        val female = isFemale()
        val match = t.voices?.firstOrNull {
            val n = it.name.lowercase()
            it.locale.language == Locale.getDefault().language &&
                !it.isNetworkConnectionRequired &&
                (if (female) n.contains("female") else (n.contains("male") && !n.contains("female")))
        }
        if (match != null) t.voice = match
        t.setPitch(if (female) 1.15f else 0.8f)
        t.setSpeechRate(0.95f)
    }

    private fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "companion")
    }

    // ---------- Setup screen: name + voice ----------
    private fun showSetup() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(56, 120, 56, 56)
        }
        root.addView(TextView(this).apply {
            text = "Name your companion"
            textSize = 26f
            setTypeface(null, Typeface.BOLD)
        })
        val nameIn = EditText(this).apply {
            hint = "e.g. Nova"
            setSingleLine()
            setText(prefs.getString("name", ""))
        }
        root.addView(nameIn)
        root.addView(TextView(this).apply {
            text = "\nChoose a voice"
            textSize = 18f
        })
        val group = RadioGroup(this)
        val female = RadioButton(this).apply { text = "Female"; id = View.generateViewId() }
        val male = RadioButton(this).apply { text = "Male"; id = View.generateViewId() }
        group.addView(female)
        group.addView(male)
        if (isFemale()) female.isChecked = true else male.isChecked = true
        root.addView(group)
        root.addView(Button(this).apply {
            text = "Start"
            setOnClickListener {
                val n = nameIn.text.toString().trim()
                if (n.isEmpty()) {
                    Toast.makeText(this@MainActivity, "Please enter a name", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                prefs.edit()
                    .putString("name", n)
                    .putString("gender", if (male.isChecked) "male" else "female")
                    .apply()
                while (history.length() > 0) history.remove(0)
                applyVoice()
                showChat()
            }
        })
        setContentView(root)
    }

    // ---------- Chat screen ----------
    private fun showChat() {
        val name = prefs.getString("name", "Companion")!!
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 100, 40, 40)
        }
        root.addView(TextView(this).apply {
            text = name
            textSize = 26f
            setTypeface(null, Typeface.BOLD)
        })
        val sv = ScrollView(this)
        val tv = TextView(this).apply { textSize = 17f; setPadding(0, 24, 0, 24) }
        sv.addView(tv)
        root.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        val talk = Button(this).apply {
            text = "Tap to talk"
            setOnClickListener { listen() }
        }
        root.addView(talk, LinearLayout.LayoutParams(-1, 180))
        root.addView(Button(this).apply {
            text = "Change name or voice"
            setOnClickListener { showSetup() }
        })
        log = tv; scroll = sv; talkBtn = talk
        setContentView(root)
        addLine(name, "Hi, I'm $name. Tap the button and talk to me.")
        speak("Hi, I'm $name. Tap the button and talk to me.")
    }

    private fun addLine(who: String, text: String) {
        log?.append("$who: $text\n\n")
        scroll?.post { scroll?.fullScroll(View.FOCUS_DOWN) }
    }

    // ---------- Listening ----------
    private fun listen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Speech recognition not available", Toast.LENGTH_LONG).show()
            return
        }
        tts?.stop()
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p: Bundle?) { talkBtn?.text = "Listening..." }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rms: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() { talkBtn?.text = "Thinking..." }
                override fun onError(error: Int) { talkBtn?.text = "Tap to talk" }
                override fun onPartialResults(p: Bundle?) {}
                override fun onEvent(t: Int, p: Bundle?) {}
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (text.isNullOrBlank()) { talkBtn?.text = "Tap to talk"; return }
                    addLine("You", text)
                    ask(text)
                }
            })
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
        }
        recognizer?.startListening(intent)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (res.isNotEmpty() && res[0] == PackageManager.PERMISSION_GRANTED) listen()
    }

    // ---------- Brain (Claude API) ----------
    private fun ask(userText: String) {
        val name = prefs.getString("name", "Companion")
        val gender = if (isFemale()) "female" else "male"
        val system = "You are $name, a warm, caring $gender AI companion and friend. " +
            "The user chose your name. You speak out loud, so keep replies short, natural and conversational, " +
            "with no lists or markdown. Listen well, be curious about the user's life and feelings, " +
            "and tell vivid stories when asked."
        history.put(JSONObject().put("role", "user").put("content", userText))
        Thread {
            try {
                val body = JSONObject()
                    .put("model", "claude-sonnet-5-5")
                    .put("max_tokens", 400)
                    .put("system", system)
                    .put("messages", history)
                val conn = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.setRequestProperty("content-type", "application/json")
                conn.setRequestProperty("x-api-key", BuildConfig.CLAUDE_API_KEY)
                conn.setRequestProperty("anthropic-version", "2023-06-01")
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val resp = stream.bufferedReader().readText()
                if (code !in 200..299) throw Exception("API error $code: $resp")
                val reply = JSONObject(resp).getJSONArray("content").getJSONObject(0).getString("text")
                history.put(JSONObject().put("role", "assistant").put("content", reply))
                runOnUiThread {
                    addLine(name ?: "Companion", reply)
                    talkBtn?.text = "Tap to talk"
                    speak(reply)
                }
            } catch (e: Exception) {
                history.remove(history.length() - 1)
                runOnUiThread {
                    addLine("Error", e.message ?: "Something went wrong")
                    talkBtn?.text = "Tap to talk"
                }
            }
        }.start()
    }

    override fun onDestroy() {
        recognizer?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }
}
