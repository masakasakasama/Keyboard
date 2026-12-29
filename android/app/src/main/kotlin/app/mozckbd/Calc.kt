package app.mozckbd

import java.math.BigDecimal
import java.math.MathContext

/** 電卓の計算。× と ÷ を先に計算する。1000+10% は 1100 */
object Calc {
    private const val OPS = "+−×÷"
    /** キーを1つ押した後の式 */
    fun press(expr: String, k: String): String {
        val num = expr.takeLastWhile { it.isDigit() || it == '.' }; val end = expr.lastOrNull()
        return when (k) {
            "C" -> ""
            "⌫" -> expr.dropLast(1)
            "=" -> eval(expr)?.let { plain(it) } ?: expr
            "%" -> if (num.isEmpty() || num == ".") expr else "$expr%"
            "." -> if ('.' in num || end == '%') expr else if (num.isEmpty()) expr + "0." else "$expr."
            in listOf("+", "−", "×", "÷") -> if (expr.isEmpty()) (if (k == "−") k else "") else if (expr == "−") expr else if (end!! in OPS) expr.dropLast(1) + k else expr + k
            else -> if (end == '%') "$expr×$k" else if (num == "0") expr.dropLast(1) + k.trimStart('0').ifEmpty { "0" } else if (num.isEmpty() && k == "00") expr + "0" else if (num.length + k.length > 15) expr else expr + k
        }
    }
    /** 式の答え。打ちかけの記号は無視する。計算できなければ null */
    fun eval(expr: String): BigDecimal? = runCatching {
        val s = expr.trimEnd('+', '−', '×', '÷'); if (s.isEmpty()) return null
        var i = 0
        fun number(): Pair<BigDecimal, Boolean> {
            val from = i; if (i < s.length && s[i] == '−') i++
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            val v = BigDecimal(s.substring(from, i).replace('−', '-').trimEnd('.')); val p = i < s.length && s[i] == '%'
            if (p) i++
            return v to p
        }
        fun term(sum: BigDecimal?): BigDecimal {
            val (a, p) = number(); val more = i < s.length && s[i] in "×÷"
            var v = if (!p) a else if (sum != null && !more) sum * a.movePointLeft(2) else a.movePointLeft(2)
            while (i < s.length && s[i] in "×÷") { val o = s[i++]; val (b, q) = number(); val x = if (q) b.movePointLeft(2) else b; v = if (o == '×') v * x else v.divide(x, MathContext(20)) }
            return v
        }
        var v = term(null)
        while (i < s.length) { val o = s[i++]; val t = term(v); v = if (o == '+') v + t else v - t }
        v.round(MathContext(12)).stripTrailingZeros()
    }.getOrNull()
    private fun plain(v: BigDecimal) = v.toPlainString().replace('-', '−')
    /** 3けたごとに , を付ける */
    fun format(v: BigDecimal): String { val (a, b) = v.toPlainString().let { it.substringBefore('.') to it.substringAfter('.', "") }; val n = a.removePrefix("-"); return (if (a.startsWith("-")) "-" else "") + n.reversed().chunked(3).joinToString(",").reversed() + if (b.isEmpty()) "" else ".$b" }
}
