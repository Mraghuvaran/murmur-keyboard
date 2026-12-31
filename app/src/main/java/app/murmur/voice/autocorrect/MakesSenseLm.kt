package app.murmur.voice.autocorrect

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * On-device port of makes-sense/keyboard-36kb (student S0, Apache-2.0):
 * a 35,856-parameter, 43-symbol character-level Llama
 * (5 layers, width 24, 4 heads, hidden 64, context 64), packed 8-bit ("MKS1", 36,060 bytes).
 *
 * The packed layout and forward pass mirror the firmware engine (`firmware/engine/model.c`).
 * Weights are dequantized once at load (`int8 * step`) and run in float.
 */
class MakesSenseLm private constructor(
    private val vocab: Int,
    private val width: Int,
    private val layers: Int,
    private val heads: Int,
    private val hidden: Int,
    val context: Int,
    private val theta: Float,
) {
    private class Table(val values: FloatArray)

    private class Layer(
        val attnNorm: Table,
        val q: Table,
        val k: Table,
        val v: Table,
        val o: Table,
        val mlpNorm: Table,
        val gate: Table,
        val up: Table,
        val down: Table,
    )

    private var symbols: Table? = null
    private var stack: Array<Layer>? = null
    private var finalNorm: Table? = null

    private val headSize = width / heads
    private val shrink = 1f / sqrt(headSize.toFloat())
    private val turn = FloatArray(headSize / 2) { j ->
        exp(-2.0f * j / headSize * ln(theta)).toFloat()
    }

    /** Token ids for [text]; lowercase, runs of spaces folded, unmapped chars become `<unk>`. */
    fun encode(text: String): IntArray {
        val out = ArrayList<Int>(text.length)
        var previousSpace = false
        for (raw in text) {
            if (raw == '<' || raw == '>') continue
            val c = raw.lowercaseChar()
            val isSpace = c == ' '
            if (isSpace && previousSpace) continue
            previousSpace = isSpace
            out.add(SYMBOL_IDS[c] ?: 8)
        }
        return out.toIntArray()
    }

    /**
     * log P(tail | prompt), teacher-forced over the last [context] symbols — the same
     * quantity as `Student._logp` in the reference implementation.
     */
    fun logProb(prompt: IntArray, tail: IntArray): Float {
        require(tail.isNotEmpty()) { "tail must not be empty" }
        val full = if (prompt.size + tail.size <= context) {
            prompt + tail
        } else {
            (prompt + tail).copyOfRange(prompt.size + tail.size - context, prompt.size + tail.size)
        }
        val start = full.size - tail.size
        if (start <= 0) return -100f // no context to condition on; never plausible in practice
        val keys = Array(layers) { Array(full.size) { FloatArray(width) } }
        val values = Array(layers) { Array(full.size) { FloatArray(width) } }
        val symbolsTable = symbols!!
        val stackLayers = stack!!
        val normFinal = finalNorm!!
        var total = 0f
        val x = FloatArray(width)
        val h = FloatArray(width)
        val mixed = FloatArray(width)
        val gate = FloatArray(hidden)
        val up = FloatArray(hidden)

        for (pos in full.indices) {
            val token = full[pos]
            val row = symbolsTable.values
            for (i in 0 until width) x[i] = row[token * width + i]

            for (l in 0 until layers) {
                val layer = stackLayers[l]
                rmsNorm(layer.attnNorm, x, h)
                val q = matmul(layer.q, h, width, width)
                val k = matmul(layer.k, h, width, width)
                val v = matmul(layer.v, h, width, width)
                rope(q, pos)
                rope(k, pos)
                keys[l][pos] = k
                values[l][pos] = v

                // Attention: each head mixes earlier positions by query/key similarity.
                val scores = FloatArray(pos + 1)
                for (head in 0 until heads) {
                    val from = head * headSize
                    var best = -1e30f
                    for (t in 0..pos) {
                        var dot = 0f
                        val key = keys[l][t]
                        for (i in 0 until headSize) dot += q[from + i] * key[from + i]
                        val score = dot * shrink
                        scores[t] = score
                        if (score > best) best = score
                    }
                    var sum = 0f
                    for (t in 0..pos) {
                        val e = exp(scores[t] - best)
                        scores[t] = e
                        sum += e
                    }
                    val per = 1f / sum
                    for (i in 0 until headSize) {
                        var acc = 0f
                        val idx = from + i
                        for (t in 0..pos) acc += scores[t] * values[l][t][idx]
                        mixed[idx] = acc * per
                    }
                }
                val o = matmul(layer.o, mixed, width, width)
                for (i in 0 until width) x[i] += o[i]

                // MLP: gate * up -> SiLU -> down, residual add.
                rmsNorm(layer.mlpNorm, x, h)
                val g = matmul(layer.gate, h, width, hidden)
                val u = matmul(layer.up, h, width, hidden)
                for (i in 0 until hidden) {
                    gate[i] = silu(g[i]) * u[i]
                }
                val down = matmul(layer.down, gate, hidden, width)
                for (i in 0 until width) x[i] += down[i]
            }

            val predictedAt = start - 1
            if (pos in predictedAt until (predictedAt + tail.size)) {
                rmsNorm(normFinal, x, h)
                val logits = matmul(symbolsTable, h, width, vocab)
                var max = -1e30f
                for (v in logits) if (v > max) max = v
                var sum = 0f
                for (v in logits) sum += exp(v - max)
                val logSum = max + ln(sum)
                val target = tail[pos - predictedAt]
                total += logits[target] - logSum
            }
        }
        return total
    }

    private fun rmsNorm(gain: Table, x: FloatArray, out: FloatArray) {
        var squares = 0f
        for (i in 0 until width) squares += x[i] * x[i]
        val scale = 1f / sqrt(squares / width + 1e-6f)
        for (i in 0 until width) out[i] = x[i] * scale * gain.values[i]
    }

    private fun rope(v: FloatArray, pos: Int) {
        val half = headSize / 2
        for (head in 0 until heads) {
            val base = head * headSize
            for (j in 0 until half) {
                val angle = pos * turn[j]
                val c = cos(angle)
                val s = sin(angle)
                val a = v[base + j]
                val b = v[base + j + half]
                v[base + j] = a * c - b * s
                v[base + j + half] = b * c + a * s
            }
        }
    }

    /** out[o] = sum_i weights[o * inputs + i] * x[i] (rows are outputs, as in MKS1). */
    private fun matmul(weights: Table, x: FloatArray, inputs: Int, outputs: Int): FloatArray {
        val out = FloatArray(outputs)
        val w = weights.values
        for (o in 0 until outputs) {
            var sum = 0f
            val base = o * inputs
            for (i in 0 until inputs) sum += w[base + i] * x[i]
            out[o] = sum
        }
        return out
    }

    private fun silu(x: Float): Float = x / (1f + exp(-x))

    companion object {
        const val SYMBOL_COUNT = 43

        val SYMBOLS: List<String> = listOf(
            "<pad>", "<s>", "</s>", "<c>", "<f>", "<g>", "<n>", "<h>", "<unk>",
            " ", "'", ".", ",", "?", "!", "-", "0",
        ) + ('a'..'z').map { it.toString() }

        private val SYMBOL_IDS: Map<Char, Int> = buildMap {
            for ((index, symbol) in SYMBOLS.withIndex()) {
                if (symbol.length == 1) put(symbol[0], index)
            }
        }

        fun parse(packed: ByteArray): MakesSenseLm {
            require(packed.size > 16 && String(packed, 0, 4, Charsets.US_ASCII) == "MKS1") { "not an MKS1 model" }
            val vocab = packed[4].toInt() and 0xFF
            val width = packed[5].toInt() and 0xFF
            val layers = packed[6].toInt() and 0xFF
            val heads = packed[7].toInt() and 0xFF
            val hidden = packed[8].toInt() and 0xFF
            val context = packed[9].toInt() and 0xFF
            val buffer = ByteBuffer.wrap(packed).order(ByteOrder.LITTLE_ENDIAN)
            val theta = buffer.getFloat(12)
            require(vocab == SYMBOL_COUNT) { "unexpected vocabulary: $vocab" }
            require(heads > 0 && width % heads == 0 && (width / heads) % 2 == 0) { "bad head shape" }
            val model = MakesSenseLm(vocab, width, layers, heads, hidden, context, theta)
            var at = 16

            fun take(count: Int): Table {
                val step = buffer.getFloat(at)
                at += 4
                val values = FloatArray(count)
                for (i in 0 until count) values[i] = packed[at + i].toFloat() * step
                at += count
                return Table(values)
            }

            model.symbols = take(vocab * width)
            model.stack = Array(layers) {
                val attnNorm = take(width)
                val q = take(width * width)
                val k = take(width * width)
                val v = take(width * width)
                val o = take(width * width)
                val mlpNorm = take(width)
                val gate = take(width * hidden)
                val up = take(width * hidden)
                val down = take(hidden * width)
                Layer(attnNorm, q, k, v, o, mlpNorm, gate, up, down)
            }
            model.finalNorm = take(width)
            return model
        }
    }
}
