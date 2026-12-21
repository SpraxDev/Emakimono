package dev.sprax.emakimono.animation

// BT.709 limited range in 16.16 fixed point
fun argbToYuv420(argb: IntArray, width: Int, height: Int, y: ByteArray, u: ByteArray, v: ByteArray) {
    convertLuma(argb, width, height, y)
    convertChroma(argb, width, height, u, v)
}

private fun convertLuma(argb: IntArray, width: Int, height: Int, y: ByteArray) {
    for (i in 0 until width * height) {
        val p = argb[i]
        y[i] = ((11966 * red(p) + 40254 * green(p) + 4064 * blue(p) + 32768 shr 16) + 16).toByte()
    }
}

private fun convertChroma(argb: IntArray, width: Int, height: Int, u: ByteArray, v: ByteArray) {
    val chromaWidth = width / 2
    for (row in 0 until height / 2) {
        for (column in 0 until chromaWidth) {
            val topLeft = 2 * row * width + 2 * column
            val a = argb[topLeft]
            val b = argb[topLeft + 1]
            val c = argb[topLeft + width]
            val d = argb[topLeft + width + 1]
            val r = red(a) + red(b) + red(c) + red(d) + 2 shr 2
            val g = green(a) + green(b) + green(c) + green(d) + 2 shr 2
            val bl = blue(a) + blue(b) + blue(c) + blue(d) + 2 shr 2
            val i = row * chromaWidth + column
            u[i] = ((-6596 * r - 22189 * g + 28785 * bl + 32768 shr 16) + 128).toByte()
            v[i] = ((28785 * r - 26145 * g - 2640 * bl + 32768 shr 16) + 128).toByte()
        }
    }
}

private fun red(p: Int) = p shr 16 and 255

private fun green(p: Int) = p shr 8 and 255

private fun blue(p: Int) = p and 255
