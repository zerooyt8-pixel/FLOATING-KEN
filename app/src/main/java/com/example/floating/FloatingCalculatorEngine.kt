package com.example.floating

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Pure Kotlin calculator engine for the Stay-On-Top Floating Calculator tool.
 */
class FloatingCalculatorEngine {
    var displayText: String = "0"
        private set
    var expressionHint: String = ""
        private set

    private var accumulator: BigDecimal? = null
    private var pendingOp: String? = null
    private var resetInputOnNextDigit: Boolean = false
    private var errorState: Boolean = false

    fun onDigit(digit: Char) {
        if (digit !in '0'..'9') return
        if (errorState) clearAll()
        if (resetInputOnNextDigit || displayText == "0") {
            displayText = digit.toString()
            resetInputOnNextDigit = false
        } else if (displayText.length < 14) {
            displayText += digit
        }
    }

    fun onDecimal() {
        if (errorState) clearAll()
        if (resetInputOnNextDigit) {
            displayText = "0."
            resetInputOnNextDigit = false
        } else if (!displayText.contains('.')) {
            displayText += "."
        }
    }

    fun onBackspace() {
        if (errorState || resetInputOnNextDigit) {
            displayText = "0"
            errorState = false
            resetInputOnNextDigit = false
            return
        }
        displayText = if (displayText.length <= 1 || (displayText.length == 2 && displayText.startsWith("-"))) {
            "0"
        } else {
            displayText.dropLast(1)
        }
    }

    fun onToggleSign() {
        if (errorState || displayText == "0" || displayText == "0.") return
        displayText = if (displayText.startsWith("-")) {
            displayText.removePrefix("-")
        } else {
            "-$displayText"
        }
    }

    fun onPercent() {
        if (errorState) return
        val current = displayText.toBigDecimalOrNull() ?: return
        val result = current.divide(BigDecimal(100), MathContext.DECIMAL64)
        displayText = formatNumber(result)
        resetInputOnNextDigit = true
    }

    fun onOperator(op: String) {
        if (op !in setOf("+", "-", "×", "÷")) return
        if (errorState) clearAll()
        val current = displayText.toBigDecimalOrNull() ?: BigDecimal.ZERO
        if (accumulator != null && pendingOp != null && !resetInputOnNextDigit) {
            val computed = evaluate(accumulator!!, current, pendingOp!!)
            if (computed == null) {
                setError()
                return
            }
            accumulator = computed
            displayText = formatNumber(computed)
        } else {
            accumulator = current
        }
        pendingOp = op
        expressionHint = "${formatNumber(accumulator!!)} $op"
        resetInputOnNextDigit = true
    }

    fun onEquals() {
        if (errorState) return
        val acc = accumulator ?: return
        val op = pendingOp ?: return
        val current = displayText.toBigDecimalOrNull() ?: BigDecimal.ZERO
        val computed = evaluate(acc, current, op)
        if (computed == null) {
            setError()
            return
        }
        expressionHint = "${formatNumber(acc)} $op ${formatNumber(current)} ="
        displayText = formatNumber(computed)
        accumulator = null
        pendingOp = null
        resetInputOnNextDigit = true
    }

    fun clearAll() {
        displayText = "0"
        expressionHint = ""
        accumulator = null
        pendingOp = null
        resetInputOnNextDigit = false
        errorState = false
    }

    private fun setError() {
        displayText = "Error"
        expressionHint = ""
        accumulator = null
        pendingOp = null
        resetInputOnNextDigit = true
        errorState = true
    }

    private fun evaluate(a: BigDecimal, b: BigDecimal, op: String): BigDecimal? {
        return when (op) {
            "+" -> a.add(b, MathContext.DECIMAL64)
            "-" -> a.subtract(b, MathContext.DECIMAL64)
            "×" -> a.multiply(b, MathContext.DECIMAL64)
            "÷" -> {
                if (b.compareTo(BigDecimal.ZERO) == 0) {
                    null
                } else {
                    a.divide(b, 10, RoundingMode.HALF_UP)
                }
            }
            else -> null
        }
    }

    private fun formatNumber(value: BigDecimal): String {
        val stripped = if (value.compareTo(BigDecimal.ZERO) == 0) {
            BigDecimal.ZERO
        } else {
            value.stripTrailingZeros()
        }
        val plain = stripped.toPlainString()
        return if (plain.length > 15) {
            value.round(MathContext(10, RoundingMode.HALF_UP)).stripTrailingZeros().toPlainString()
        } else {
            plain
        }
    }
}
