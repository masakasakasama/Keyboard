// 前回版エンジン（JapaneseInputEngine / Dictionary / EnglishText を無改造で使用）を
// Mozc の橋渡しと同じコマンドで動かす。
import android.content.Context
import com.msakasaka.keyboard.engine.*
import com.msakasaka.keyboard.util.EnglishText
import java.util.concurrent.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.setMain

fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

@OptIn(ExperimentalCoroutinesApi::class)
fun main(args: Array<String>) {
    val main = Executors.newSingleThreadExecutor { Thread(it).apply { isDaemon = true } }
    Dispatchers.setMain(main.asCoroutineDispatcher())
    var ctx = Context(args[0])
    val snaps = LinkedBlockingQueue<EngineSnapshot>()
    fun make() = JapaneseInputEngine(Dictionary(ctx)).also { e -> e.onStateChanged = { snaps.add(it) } }
    var eng = make()
    fun <T> ui(f: () -> T): T = main.submit(Callable { f() }).get()
    fun await(p: (EngineSnapshot) -> Boolean): EngineSnapshot {
        while (true) { val s = snaps.poll(60, TimeUnit.SECONDS) ?: error("timeout"); if (p(s)) return s }
    }
    fun json(s: EngineSnapshot) = "{\"preedit\":[[${q(s.composing)},${q(s.currentCandidate)}]],\"cands\":[${s.candidates.take(40).joinToString(",") { q(it) }}]}"
    val out = java.io.PrintStream(System.out, true, "UTF-8")
    var last: EngineSnapshot? = null
    fun type(r: String): EngineSnapshot {
        ui { eng.reset() }; snaps.clear()
        ui { eng.appendChar(r) }
        return await { it.composing == r && it.candidates.isNotEmpty() }.also { last = it }
    }
    for (line in System.`in`.bufferedReader(Charsets.UTF_8).lineSequence()) {
        val f = line.split('\t'); val a = f.getOrElse(1) { "" }
        out.println(when (f[0]) {
            "clear" -> { ctx = Context(args[0]); eng = make(); "{}" }
            "en" -> { ui { eng.setMode(InputMode.ENGLISH) }; "{}" }
            "type" -> json(type(a))
            "steps" -> "[" + a.indices.joinToString(",") { json(type(a.substring(0, it + 1))) } + "]"
            "space" -> { ui { eng.startConversion() }; json(await { it.state == InputState.SEGMENTED || it.state == InputState.CONVERTING }) }
            "pick" -> {
                val i = last!!.candidates.indexOf(a)
                if (i < 0) "{\"error\":\"notfound\"}" else "{\"result\":${q(ui { eng.selectCandidate(i) })}}"
            }
            "cancel" -> { ui { eng.reset() }; "{}" }
            "autocorrect" -> "{\"result\":${q(EnglishText.autoCorrect(a))}}"
            else -> "{}"
        })
    }
    System.exit(0)
}
