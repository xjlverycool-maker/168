package com.trackr.core.model

/**
 * zlib（RFC 1950）解压，只给 `.ashellyoucolorscheme` 导入用：那种文件是 zlib + Base64 编码的 JSON。
 * 纯 Kotlin 实现，各平台行为一致；数据不是合法的 zlib 流时返回 null。
 */
internal object Zlib {

    private const val MAX_OUTPUT = 1024 * 1024

    private val CODE_LENGTH_ORDER = intArrayOf(16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15)
    private val LENGTH_BASE = intArrayOf(
        3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31, 35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258
    )
    private val LENGTH_EXTRA = intArrayOf(
        0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0
    )
    private val DISTANCE_BASE = intArrayOf(
        1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193, 257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577
    )
    private val DISTANCE_EXTRA = intArrayOf(
        0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13
    )
    private val FIXED_LITERAL = Huffman(IntArray(288) { when (it) { in 0..143 -> 8; in 144..255 -> 9; in 256..279 -> 7; else -> 8 } })
    private val FIXED_DISTANCE = Huffman(IntArray(30) { 5 })

    /** 解压 [input]；头不是 zlib、数据不完整或解压后超过 1 MB 都给 null */
    fun inflate(input: ByteArray): ByteArray? = try {
        val cmf = input[0].toInt() and 0xFF
        val flags = input[1].toInt() and 0xFF
        require(cmf and 0x0F == 8 && ((cmf shl 8) or flags) % 31 == 0)
        val reader = BitReader(input, if (flags and 0x20 != 0) 6 else 2)
        val out = Output(input.size * 4)
        var last = false
        while (!last) {
            last = reader.bits(1) == 1
            when (reader.bits(2)) {
                0 -> {
                    reader.alignToByte()
                    val length = reader.readByte() or (reader.readByte() shl 8)
                    val check = reader.readByte() or (reader.readByte() shl 8)
                    require(length == check.inv() and 0xFFFF)
                    reader.copyTo(out, length)
                }
                1 -> inflateBlock(reader, out, FIXED_LITERAL, FIXED_DISTANCE)
                2 -> {
                    val literalCount = reader.bits(5) + 257
                    val distanceCount = reader.bits(5) + 1
                    val codeLengths = readCodeLengths(reader)
                    val lengths = readLengths(reader, codeLengths, literalCount + distanceCount)
                    inflateBlock(
                        reader,
                        out,
                        Huffman(lengths.copyOfRange(0, literalCount)),
                        Huffman(lengths.copyOfRange(literalCount, lengths.size))
                    )
                }
                else -> throw IllegalArgumentException("bad block type")
            }
        }
        out.toByteArray()
    } catch (_: Exception) {
        null
    }

    /** 动态 Huffman 块头里的 19 个「码长编码」的码长 */
    private fun readCodeLengths(reader: BitReader): Huffman {
        val count = reader.bits(4) + 4
        val lengths = IntArray(19)
        repeat(count) { lengths[CODE_LENGTH_ORDER[it]] = reader.bits(3) }
        return Huffman(lengths)
    }

    /** 字面量 / 长度和距离两张表的码长（16 / 17 / 18 是重复前一个码长、重复 0 的简写） */
    private fun readLengths(reader: BitReader, codeLengths: Huffman, total: Int): IntArray {
        val lengths = IntArray(total)
        var index = 0
        while (index < total) {
            when (val symbol = codeLengths.decode(reader)) {
                in 0..15 -> lengths[index++] = symbol
                16 -> {
                    require(index > 0)
                    val previous = lengths[index - 1]
                    index = fill(lengths, index, 3 + reader.bits(2), previous)
                }
                17 -> index = fill(lengths, index, 3 + reader.bits(3), 0)
                18 -> index = fill(lengths, index, 11 + reader.bits(7), 0)
                else -> throw IllegalArgumentException("bad code length symbol")
            }
        }
        return lengths
    }

    private fun fill(lengths: IntArray, from: Int, count: Int, value: Int): Int {
        require(from + count <= lengths.size)
        for (i in from until from + count) lengths[i] = value
        return from + count
    }

    private fun inflateBlock(reader: BitReader, out: Output, literal: Huffman, distance: Huffman) {
        while (true) {
            val symbol = literal.decode(reader)
            when {
                symbol < 256 -> out.write(symbol)
                symbol == 256 -> return
                else -> {
                    val lengthIndex = symbol - 257
                    require(lengthIndex < LENGTH_BASE.size)
                    val length = LENGTH_BASE[lengthIndex] + reader.bits(LENGTH_EXTRA[lengthIndex])
                    val distanceSymbol = distance.decode(reader)
                    require(distanceSymbol < DISTANCE_BASE.size)
                    val back = DISTANCE_BASE[distanceSymbol] + reader.bits(DISTANCE_EXTRA[distanceSymbol])
                    require(back <= out.size)
                    out.copyFrom(back, length)
                }
            }
        }
    }

    /** 规范 Huffman 解码表：按码长数符号，逐位读码字 */
    private class Huffman(lengths: IntArray) {
        private val counts = IntArray(16)
        private val symbols = IntArray(lengths.size)

        init {
            lengths.forEach { counts[it]++ }
            counts[0] = 0
            val offsets = IntArray(16)
            for (i in 1..15) offsets[i] = offsets[i - 1] + counts[i - 1]
            lengths.forEachIndexed { symbol, length ->
                if (length != 0) symbols[offsets[length]++] = symbol
            }
        }

        fun decode(reader: BitReader): Int {
            var code = 0
            var first = 0
            var index = 0
            for (length in 1..15) {
                code = code or reader.bits(1)
                val count = counts[length]
                if (code - first < count) return symbols[index + (code - first)]
                index += count
                first = (first + count) shl 1
                code = code shl 1
            }
            throw IllegalArgumentException("bad huffman code")
        }
    }

    /** LSB 优先的位读取器 */
    private class BitReader(private val data: ByteArray, private var pos: Int) {
        private var buffer = 0
        private var count = 0

        fun bits(n: Int): Int {
            if (n == 0) return 0
            while (count < n) {
                if (pos >= data.size) throw IllegalArgumentException("truncated")
                buffer = buffer or ((data[pos++].toInt() and 0xFF) shl count)
                count += 8
            }
            val value = buffer and ((1 shl n) - 1)
            buffer = buffer ushr n
            count -= n
            return value
        }

        /** 丢掉当前字节里剩下的位；多读进来的整字节退回去，下一个块按字节读 */
        fun alignToByte() {
            val drop = count % 8
            pos -= (count - drop) / 8
            buffer = 0
            count = 0
        }

        fun readByte(): Int {
            if (pos >= data.size) throw IllegalArgumentException("truncated")
            return data[pos++].toInt() and 0xFF
        }

        fun copyTo(out: Output, length: Int) {
            if (pos + length > data.size) throw IllegalArgumentException("truncated")
            out.write(data, pos, length)
            pos += length
        }
    }

    private class Output(initialCapacity: Int) {
        private var buffer = ByteArray(initialCapacity.coerceAtLeast(64))
        var size = 0
            private set

        fun write(byte: Int) {
            ensure(size + 1)
            buffer[size++] = byte.toByte()
        }

        fun write(source: ByteArray, from: Int, length: Int) {
            ensure(size + length)
            source.copyInto(buffer, size, from, from + length)
            size += length
        }

        /** 复制已经写出的 [distance] 字节之前的 [length] 字节（距离可以比长度短，字节会重复） */
        fun copyFrom(distance: Int, length: Int) {
            ensure(size + length)
            var from = size - distance
            repeat(length) { buffer[size++] = buffer[from++] }
        }

        private fun ensure(capacity: Int) {
            if (capacity <= buffer.size) return
            require(capacity <= MAX_OUTPUT)
            buffer = buffer.copyOf(maxOf(capacity, buffer.size * 2))
        }

        fun toByteArray(): ByteArray = buffer.copyOf(size)
    }
}
