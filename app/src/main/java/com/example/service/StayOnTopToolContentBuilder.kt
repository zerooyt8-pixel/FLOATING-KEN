package com.example.service

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.example.R
import com.example.floating.FloatingCalculatorEngine
import com.example.floating.FloatingWindowLauncher
import kotlin.math.roundToInt

enum class FloatingToolMode(val title: String) {
    BROWSER("Floating Browser"),
    NOTES("Floating Notes"),
    CALCULATOR("Floating Calc"),
}

internal data class BrowserToolViews(
    val root: LinearLayout,
    val webView: WebView,
    val urlInput: EditText,
)

/**
 * Builds the inner tool surfaces (Always-On-Top Browser, Notes, Calculator)
 * styled in Black Chrome / Dark Silver for StayOnTopWindowHost.
 */
internal object StayOnTopToolContentBuilder {

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    fun buildBrowserView(
        context: Context,
        initialUrl: String,
        onRequestKeyboardFocus: (View, Boolean) -> Unit,
        onReleaseKeyboardFocus: () -> Unit,
        onUrlChanged: (String) -> Unit,
    ): BrowserToolViews {
        fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).roundToInt()

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }

        // Compact navigation + URL bar
        val navBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(6))
        }

        fun navIconBtn(drawableRes: Int, desc: String): ImageView {
            return ImageView(context).apply {
                setImageResource(drawableRes)
                setColorFilter(Color.parseColor("#FFE2E8F0"))
                contentDescription = desc
                setPadding(dp(6), dp(6), dp(6), dp(6))
                background = GradientDrawable().apply {
                    cornerRadius = dp(8).toFloat()
                    setColor(Color.parseColor("#FF1D222B"))
                    setStroke(1, Color.parseColor("#FF464F5E"))
                }
            }
        }

        val backBtn = navIconBtn(R.drawable.ic_fk_web_back, "Back")
        val forwardBtn = navIconBtn(R.drawable.ic_fk_web_forward, "Forward")
        val refreshBtn = navIconBtn(R.drawable.ic_fk_web_refresh, "Refresh")

        val urlInput = EditText(context).apply {
            setText(initialUrl)
            hint = "Search or URL..."
            setHintTextColor(Color.parseColor("#FF8C96A6"))
            setTextColor(Color.WHITE)
            textSize = 12f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor("#FF0F1319"))
                setStroke(1, Color.parseColor("#FF586273"))
            }
        }

        navBar.addView(backBtn, LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(4) })
        navBar.addView(forwardBtn, LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(4) })
        navBar.addView(refreshBtn, LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(6) })
        navBar.addView(
            urlInput,
            LinearLayout.LayoutParams(0, dp(30), 1f),
        )
        container.addView(navBar)

        // Quick bookmark chips (Google, YouTube, FB, Messenger, TikTok)
        val quickSites = listOf(
            "Google" to "https://www.google.com",
            "YouTube" to "https://m.youtube.com",
            "Facebook" to "https://m.facebook.com",
            "TikTok" to "https://www.tiktok.com",
            "ChatGPT" to "https://chatgpt.com",
        )
        val chipsScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(dp(8), 0, dp(8), dp(5))
        }
        val chipsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        chipsScroll.addView(chipsRow)

        val progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#FFE2E8F0"))
        }

        val webView = WebView(context).apply {
            setBackgroundColor(Color.parseColor("#FF101318"))
            isFocusable = true
            isFocusableInTouchMode = true
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                loadWithOverviewMode = true
                useWideViewPort = true
                builtInZoomControls = true
                displayZoomControls = false
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return false
                    return !(url.startsWith("http://") || url.startsWith("https://"))
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (!url.isNullOrBlank()) {
                        urlInput.setText(url)
                        onUrlChanged(url)
                    }
                    progressBar.visibility = View.GONE
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (newProgress in 1..99) {
                        progressBar.visibility = View.VISIBLE
                        progressBar.progress = newProgress
                    } else {
                        progressBar.visibility = View.GONE
                    }
                }
            }
            setOnTouchListener { v, event ->
                if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                    onRequestKeyboardFocus(v, false)
                }
                false
            }
        }

        quickSites.forEach { (label, siteUrl) ->
            val chip = TextView(context).apply {
                text = label
                setTextColor(Color.parseColor("#FFDCE4EE"))
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(9), dp(4), dp(9), dp(4))
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(Color.parseColor("#FF1C212A"))
                    setStroke(1, Color.parseColor("#FF4A5464"))
                }
                setOnClickListener {
                    onReleaseKeyboardFocus()
                    urlInput.setText(siteUrl)
                    webView.loadUrl(siteUrl)
                    onUrlChanged(siteUrl)
                }
            }
            chipsRow.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { rightMargin = dp(5) })
        }

        container.addView(chipsScroll)
        container.addView(progressBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(2)))
        container.addView(
            webView,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
        )

        urlInput.setOnTouchListener { v, _ ->
            onRequestKeyboardFocus(v, true)
            false
        }
        urlInput.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                val target = FloatingWindowLauncher.normalizeBrowserInput(v.text?.toString().orEmpty())
                urlInput.setText(target)
                webView.loadUrl(target)
                onUrlChanged(target)
                onReleaseKeyboardFocus()
                true
            } else {
                false
            }
        }

        backBtn.setOnClickListener {
            onReleaseKeyboardFocus()
            if (webView.canGoBack()) webView.goBack()
        }
        forwardBtn.setOnClickListener {
            onReleaseKeyboardFocus()
            if (webView.canGoForward()) webView.goForward()
        }
        refreshBtn.setOnClickListener {
            onReleaseKeyboardFocus()
            webView.reload()
        }

        val normalizedInitial = FloatingWindowLauncher.normalizeBrowserInput(initialUrl)
        urlInput.setText(normalizedInitial)
        webView.loadUrl(normalizedInitial)

        return BrowserToolViews(
            root = container,
            webView = webView,
            urlInput = urlInput,
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    fun buildNotesView(
        context: Context,
        onRequestKeyboardFocus: (View, Boolean) -> Unit,
        onReleaseKeyboardFocus: () -> Unit,
    ): LinearLayout {
        fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).roundToInt()
        val prefs = context.getSharedPreferences("floating_ken_notes_store", Context.MODE_PRIVATE)

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(10))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }

        val toolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(6))
        }
        val statusTv = TextView(context).apply {
            text = "Tap text to type • Auto-saved"
            setTextColor(Color.parseColor("#FF9EA8B8"))
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        fun pillAction(label: String, onClick: () -> Unit): TextView {
            return TextView(context).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(9), dp(4), dp(9), dp(4))
                background = GradientDrawable().apply {
                    cornerRadius = dp(8).toFloat()
                    setColor(Color.parseColor("#FF202631"))
                    setStroke(1, Color.parseColor("#FF586273"))
                }
                setOnClickListener { onClick() }
            }
        }

        val noteEditor = EditText(context).apply {
            setText(prefs.getString("saved_note", "") ?: "")
            hint = "Write quick notes, codes, or reminders while using other apps..."
            setHintTextColor(Color.parseColor("#FF7A8494"))
            setTextColor(Color.WHITE)
            textSize = 13.5f
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#FF0C0F14"))
                setStroke(1, Color.parseColor("#FF3B4352"))
            }
            setOnTouchListener { v, _ ->
                onRequestKeyboardFocus(v, true)
                false
            }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: android.text.Editable?) {
                    prefs.edit().putString("saved_note", s?.toString().orEmpty()).apply()
                }
            })
        }

        val copyBtn = pillAction("Copy") {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("Floating Ken Note", noteEditor.text?.toString().orEmpty()))
            Toast.makeText(context, "Copied note", Toast.LENGTH_SHORT).show()
            onReleaseKeyboardFocus()
        }
        val clearBtn = pillAction("Clear") {
            noteEditor.setText("")
            prefs.edit().putString("saved_note", "").apply()
        }

        toolbar.addView(statusTv)
        toolbar.addView(copyBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { rightMargin = dp(6) })
        toolbar.addView(clearBtn)

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            addView(
                noteEditor,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }

        container.addView(toolbar)
        container.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        return container
    }

    fun buildCalculatorView(context: Context): LinearLayout {
        fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).roundToInt()
        val engine = FloatingCalculatorEngine()

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(10))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }

        val displayCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#FF0A0D12"))
                setStroke(1, Color.parseColor("#FF3B4352"))
            }
        }
        val exprView = TextView(context).apply {
            text = ""
            setTextColor(Color.parseColor("#FF8F9AA9"))
            textSize = 11.5f
            maxLines = 1
            gravity = Gravity.END
        }
        val resultView = TextView(context).apply {
            text = "0"
            setTextColor(Color.WHITE)
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            gravity = Gravity.END
        }
        displayCard.addView(exprView)
        displayCard.addView(resultView)
        container.addView(
            displayCard,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8) },
        )

        fun syncDisplay() {
            exprView.text = engine.expressionHint
            resultView.text = engine.displayText
        }

        val rows = listOf(
            listOf("C", "⌫", "%", "÷"),
            listOf("7", "8", "9", "×"),
            listOf("4", "5", "6", "-"),
            listOf("1", "2", "3", "+"),
            listOf("±", "0", ".", "="),
        )

        rows.forEach { rowKeys ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                ).apply { bottomMargin = dp(4) }
            }
            rowKeys.forEachIndexed { idx, key ->
                val isAccent = key == "="
                val isOp = key in setOf("÷", "×", "-", "+", "C", "⌫", "%")
                val btn = TextView(context).apply {
                    text = key
                    gravity = Gravity.CENTER
                    textSize = 15f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(
                        when {
                            isAccent -> Color.parseColor("#FF0B0E14")
                            isOp -> Color.parseColor("#FFE2E8F0")
                            else -> Color.WHITE
                        },
                    )
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(
                            when {
                                isAccent -> Color.parseColor("#FFDDE5F0")
                                isOp -> Color.parseColor("#FF252C38")
                                else -> Color.parseColor("#FF161B23")
                            },
                        )
                        setStroke(1, Color.parseColor("#FF464F5E"))
                    }
                    setOnClickListener {
                        when (key) {
                            "C" -> engine.clearAll()
                            "⌫" -> engine.onBackspace()
                            "%" -> engine.onPercent()
                            "±" -> engine.onToggleSign()
                            "." -> engine.onDecimal()
                            "=" -> engine.onEquals()
                            in setOf("+", "-", "×", "÷") -> engine.onOperator(key)
                            else -> engine.onDigit(key.first())
                        }
                        syncDisplay()
                    }
                }
                row.addView(
                    btn,
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                        if (idx < rowKeys.lastIndex) rightMargin = dp(4)
                    },
                )
            }
            container.addView(row)
        }

        return container
    }
}
