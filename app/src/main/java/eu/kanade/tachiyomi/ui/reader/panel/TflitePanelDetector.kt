package eu.kanade.tachiyomi.ui.reader.panel

import android.content.Context
import android.graphics.Bitmap
import eu.kanade.tachiyomi.diagnostic.DiagLog
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Komiho: Manga109 训练的 YOLO 分镜检测器（CPU INT8）。
 *
 * 模型只负责输出 panel / text 两类框；阅读顺序、合并、拆分和整页回退由纯 Kotlin 层处理。
 * 推理器非线程安全，所有调用由 [PanelRepository] 串行化。
 */
internal class TflitePanelDetector private constructor(
    private val interpreter: Interpreter,
) : AutoCloseable {

    private val inputTensor = interpreter.getInputTensor(0)
    private val outputTensor = interpreter.getOutputTensor(0)
    private val inputSize: Int
    private val inputDataType: DataType
    private val inputScale: Float
    private val inputZeroPoint: Int
    private val outputBuffer: ByteBuffer

    init {
        val shape = inputTensor.shape()
        require(shape.size == 4 && shape[0] == 1 && shape[3] == 3) {
            "unexpected input shape ${shape.contentToString()}; expected NHWC [1,H,W,3]"
        }
        require(shape[1] == shape[2]) {
            "non-square input ${shape.contentToString()} is not supported"
        }
        require(interpreter.inputTensorCount == 1 && interpreter.outputTensorCount == 1) {
            "unexpected tensor counts: inputs=${interpreter.inputTensorCount} " +
                "outputs=${interpreter.outputTensorCount}"
        }
        require(
            inputTensor.dataType() == DataType.FLOAT32 ||
                inputTensor.dataType() == DataType.UINT8 ||
                inputTensor.dataType() == DataType.INT8,
        ) {
            "unsupported input type ${inputTensor.dataType()}"
        }

        inputSize = shape[1]
        inputDataType = inputTensor.dataType()
        val quantization = inputTensor.quantizationParams()
        inputScale = quantization.scale
        inputZeroPoint = quantization.zeroPoint

        val outputShape = outputTensor.shape()
        require(outputShape.size == 3 && outputShape[0] == 1 && outputShape[2] == 6) {
            "unexpected output shape ${outputShape.contentToString()}; expected [1,N,6]"
        }
        require(
            outputTensor.dataType() == DataType.FLOAT32 ||
                outputTensor.dataType() == DataType.UINT8 ||
                outputTensor.dataType() == DataType.INT8,
        ) {
            "unsupported output type ${outputTensor.dataType()}"
        }
        outputBuffer = ByteBuffer.allocateDirect(outputTensor.numBytes())
            .order(ByteOrder.nativeOrder())

        DiagLog.i(
            TAG,
            "model loaded input=${shape.contentToString()} type=$inputDataType " +
                "scale=$inputScale zero=$inputZeroPoint " +
                "output=${outputShape.contentToString()} type=${outputTensor.dataType()} " +
                "outputs=${interpreter.outputTensorCount}",
        )
    }

    fun detect(
        page: Bitmap,
        rightToLeft: Boolean,
        spread: Boolean,
        invertDoublePages: Boolean,
        orderingMode: PanelOrderingMode = PanelOrderingMode.AUTO,
        viewportHeightWidth: Float = 0f,
    ): PanelPage {
        val started = android.os.SystemClock.uptimeMillis()
        val result = runCatching { run(page) }
            .getOrElse { error ->
                DiagLog.e(TAG, "inference failed; fall back to full page", error)
                return PanelPage.fullPage(page.width, page.height)
            }

        val (panels, reliable) = PanelPipeline.zoomRegions(
            panels = result.panels,
            bubbles = result.bubbles,
            pageWidth = page.width,
            pageHeight = page.height,
            rightToLeft = rightToLeft,
            spread = spread,
            invertDoublePages = invertDoublePages,
            orderingMode = orderingMode,
            viewportHeightWidth = viewportHeightWidth,
        )
        val elapsed = android.os.SystemClock.uptimeMillis() - started
        DiagLog.d(
            TAG,
            "detect page=${page.width}x${page.height} panels=${result.panels.size} " +
                "bubbles=${result.bubbles.size} planned=${panels.size} " +
                "overlap=${PanelReliability.overlapScore(result.panels)} " +
                "reliable=$reliable rtl=$rightToLeft spread=$spread order=$orderingMode ms=$elapsed",
        )
        return PanelPage(
            panels = panels,
            pageWidth = page.width,
            pageHeight = page.height,
            reliable = reliable,
        )
    }

    private fun run(page: Bitmap): DetectResult {
        val safePage = if (page.config == Bitmap.Config.ARGB_8888 && !page.isRecycled) {
            page
        } else {
            page.copy(Bitmap.Config.ARGB_8888, false)
                ?: return DetectResult(emptyList(), emptyList(), page.width, page.height)
        }

        try {
            val letterbox = Letterbox.fit(safePage.width, safePage.height, inputSize)
            val resized = Bitmap.createScaledBitmap(
                safePage,
                letterbox.newWidth,
                letterbox.newHeight,
                true,
            )
            val input = try {
                buildInput(resized, letterbox)
            } finally {
                if (resized !== safePage) resized.recycle()
            }

            outputBuffer.rewind()
            synchronized(this) {
                interpreter.run(input, outputBuffer)
            }

            val raw = readOutputFloats()
            return decode(raw, outputTensor.shape(), letterbox, safePage.width, safePage.height)
        } finally {
            if (safePage !== page) safePage.recycle()
        }
    }

    private fun buildInput(page: Bitmap, letterbox: Letterbox): ByteBuffer {
        val bytesPerChannel = if (inputDataType == DataType.FLOAT32) 4 else 1
        val buffer = ByteBuffer.allocateDirect(inputSize * inputSize * 3 * bytesPerChannel)
            .order(ByteOrder.nativeOrder())

        val pixels = IntArray(letterbox.newWidth * letterbox.newHeight)
        page.getPixels(
            pixels,
            0,
            letterbox.newWidth,
            0,
            0,
            letterbox.newWidth,
            letterbox.newHeight,
        )

        val pad = LETTERBOX_PAD
        for (y in 0 until inputSize) {
            val sourceY = y - letterbox.padY
            for (x in 0 until inputSize) {
                val sourceX = x - letterbox.padX
                var red = pad
                var green = pad
                var blue = pad
                if (sourceX in 0 until letterbox.newWidth && sourceY in 0 until letterbox.newHeight) {
                    val pixel = pixels[sourceY * letterbox.newWidth + sourceX]
                    red = (pixel shr 16) and 0xFF
                    green = (pixel shr 8) and 0xFF
                    blue = pixel and 0xFF
                }

                if (inputDataType == DataType.FLOAT32) {
                    buffer.putFloat(red / 255f)
                    buffer.putFloat(green / 255f)
                    buffer.putFloat(blue / 255f)
                } else if (inputDataType == DataType.UINT8) {
                    buffer.put(quantizeUnsigned(red).toByte())
                    buffer.put(quantizeUnsigned(green).toByte())
                    buffer.put(quantizeUnsigned(blue).toByte())
                } else {
                    buffer.put(quantizeSigned(red).toByte())
                    buffer.put(quantizeSigned(green).toByte())
                    buffer.put(quantizeSigned(blue).toByte())
                }
            }
        }
        buffer.rewind()
        return buffer
    }

    private fun quantizeUnsigned(value: Int): Int {
        if (inputScale <= 0f) return value.coerceIn(0, 255)
        return ((value / 255f / inputScale) + inputZeroPoint)
            .roundToInt()
            .coerceIn(0, 255)
    }

    private fun quantizeSigned(value: Int): Int {
        if (inputScale <= 0f) return (value - 128).coerceIn(-128, 127)
        return ((value / 255f / inputScale) + inputZeroPoint)
            .roundToInt()
            .coerceIn(-128, 127)
    }

    private fun readOutputFloats(): FloatArray {
        outputBuffer.rewind()
        val count = outputTensor.shape().fold(1) { acc, dimension -> acc * dimension }
        val result = FloatArray(count)
        val quantization = outputTensor.quantizationParams()
        when (outputTensor.dataType()) {
            DataType.FLOAT32 -> repeat(count) { result[it] = outputBuffer.float }
            DataType.UINT8 -> repeat(count) {
                result[it] = ((outputBuffer.get().toInt() and 0xFF) - quantization.zeroPoint) *
                    quantization.scale
            }
            DataType.INT8 -> repeat(count) {
                result[it] = (outputBuffer.get().toInt() - quantization.zeroPoint) *
                    quantization.scale
            }
            else -> repeat(count) { result[it] = outputBuffer.float }
        }
        return result
    }

    private fun decode(
        raw: FloatArray,
        shape: IntArray,
        letterbox: Letterbox,
        pageWidth: Int,
        pageHeight: Int,
    ): DetectResult {
        if (shape.size != 3) {
            return DetectResult(emptyList(), emptyList(), pageWidth, pageHeight)
        }

        val first = shape[1]
        val second = shape[2]
        if (first <= 0 || second <= 0) {
            return DetectResult(emptyList(), emptyList(), pageWidth, pageHeight)
        }

        val transposed = first < second
        val attributes = if (transposed) first else second
        val predictions = if (transposed) second else first
        if (attributes < 6 || predictions <= 0) {
            return DetectResult(emptyList(), emptyList(), pageWidth, pageHeight)
        }

        fun at(prediction: Int, attribute: Int): Float {
            return if (transposed) {
                raw[attribute * predictions + prediction]
            } else {
                raw[prediction * attributes + attribute]
            }
        }

        var maxCoordinate = 0f
        for (index in 0 until predictions) {
            // 只让通过阈值和类别校验的行参与尺度判断，避免低分脏行把归一化坐标误判成像素坐标。
            val score = at(index, 4)
            val classId = at(index, 5).roundToInt()
            if (!score.isFinite() || score < CONFIDENCE_THRESHOLD) continue
            if (classId != CLASS_PANEL && classId != CLASS_TEXT) continue
            val value = maxOf(at(index, 0), at(index, 1), at(index, 2), at(index, 3))
            if (value.isFinite()) {
                maxCoordinate = max(maxCoordinate, value)
            }
        }
        val coordinateScale = if (maxCoordinate <= 1.5f) inputSize.toFloat() else 1f

        val panelBoxes = ArrayList<Box>()
        val bubbleBoxes = ArrayList<Box>()
        for (prediction in 0 until predictions) {
            // 当前模型是端到端输出：[x1, y1, x2, y2, score, classId]。
            val score = at(prediction, 4)
            val classId = at(prediction, 5).roundToInt()

            if (!score.isFinite() || score < CONFIDENCE_THRESHOLD) continue
            if (classId != CLASS_PANEL && classId != CLASS_TEXT) continue

            val firstCoordinate = at(prediction, 0) * coordinateScale
            val secondCoordinate = at(prediction, 1) * coordinateScale
            val thirdCoordinate = at(prediction, 2) * coordinateScale
            val fourthCoordinate = at(prediction, 3) * coordinateScale
            if (!firstCoordinate.isFinite() || !secondCoordinate.isFinite() ||
                !thirdCoordinate.isFinite() || !fourthCoordinate.isFinite()
            ) {
                continue
            }

            // 当前模型是 YOLO26 的 end-to-end 输出，坐标已经是 xyxy。
            val left = firstCoordinate
            val top = secondCoordinate
            val right = thirdCoordinate
            val bottom = fourthCoordinate

            val width = right - left
            val height = bottom - top
            if (width <= 0f || height <= 0f) continue
            if (classId == CLASS_PANEL && width * height < MIN_PANEL_AREA * inputSize * inputSize) {
                continue
            }

            val box = Box(left, top, right, bottom, score)
            if (classId == CLASS_PANEL) panelBoxes += box else bubbleBoxes += box
        }

        return DetectResult(
            panels = suppress(panelBoxes).mapNotNull {
                it.toPanel(letterbox, pageWidth, pageHeight)
            },
            bubbles = bubbleBoxes.mapNotNull {
                it.toPanel(letterbox, pageWidth, pageHeight)
            },
            pageWidth = pageWidth,
            pageHeight = pageHeight,
        )
    }

    private fun suppress(boxes: List<Box>): List<Box> {
        if (boxes.size <= 1) return boxes
        val kept = ArrayList<Box>(boxes.size)
        for (box in boxes.sortedByDescending { it.score }) {
            // kept 里全是分数不低于当前框的框。只判断当前框是否已被更高分框吸收，
            // 不能反过来删除 kept；但也不能让整页大框把内部真实分镜当作冗余删光。
            val redundant = kept.any { other ->
                val boxInOther = containedFraction(box, other) > CONTAINMENT_THRESHOLD
                val otherInBox = containedFraction(other, box) > CONTAINMENT_THRESHOLD
                (
                    !boxInOther && !otherInBox &&
                        (
                            intersectionOverUnion(box, other) > NMS_IOU ||
                                overlapFraction(box, other) > OVERLAP_FRACTION
                            )
                    ) ||
                    (boxInOther && other.area <= box.area * CONTAINER_AREA_RATIO)
            }
            if (redundant) continue
            kept += box
        }

        // 再踢掉“整页大框”：它包含多个小分镜，是页面背景而不是一个真实面板。
        // 若它分数最高，前面的循环会保留所有小框，但大框本身仍在 kept 里。
        return kept.filterNot { candidate ->
            val children = kept.count { other ->
                other !== candidate &&
                    candidate.area > other.area * CONTAINER_AREA_RATIO &&
                    containedFraction(other, candidate) > CONTAINMENT_THRESHOLD
            }
            candidate.area >= BACKGROUND_BOX_AREA && children >= 2
        }
    }

    private fun overlapFraction(a: Box, b: Box): Float {
        val minArea = minOf(a.area, b.area)
        if (minArea <= 0f) return 0f
        return a.intersectionArea(b) / minArea
    }

    private fun containedFraction(inner: Box, outer: Box): Float {
        val area = inner.area
        if (area <= 0f) return 0f
        return inner.intersectionArea(outer) / area
    }

    private fun intersectionOverUnion(a: Box, b: Box): Float {
        val intersection = a.intersectionArea(b)
        val union = a.area + b.area - intersection
        return if (union <= 0f) 0f else intersection / union
    }

    override fun close() {
        runCatching { interpreter.close() }
    }

    private data class DetectResult(
        val panels: List<Panel>,
        val bubbles: List<Panel>,
        val pageWidth: Int,
        val pageHeight: Int,
    )

    private data class Box(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val score: Float,
    ) {
        val width: Float get() = (right - left).coerceAtLeast(0f)
        val height: Float get() = (bottom - top).coerceAtLeast(0f)
        val area: Float get() = width * height

        fun intersectionArea(other: Box): Float {
            val w = (minOf(right, other.right) - maxOf(left, other.left)).coerceAtLeast(0f)
            val h = (minOf(bottom, other.bottom) - maxOf(top, other.top)).coerceAtLeast(0f)
            return w * h
        }

        fun toPanel(letterbox: Letterbox, pageWidth: Int, pageHeight: Int): Panel? {
            if (pageWidth <= 0 || pageHeight <= 0 || letterbox.scale <= 0f) return null
            val normalizedLeft = ((left - letterbox.padX) / letterbox.scale / pageWidth)
                .coerceIn(0f, 1f)
            val normalizedTop = ((top - letterbox.padY) / letterbox.scale / pageHeight)
                .coerceIn(0f, 1f)
            val normalizedRight = ((right - letterbox.padX) / letterbox.scale / pageWidth)
                .coerceIn(0f, 1f)
            val normalizedBottom = ((bottom - letterbox.padY) / letterbox.scale / pageHeight)
                .coerceIn(0f, 1f)
            if (normalizedRight <= normalizedLeft || normalizedBottom <= normalizedTop) return null
            return Panel(normalizedLeft, normalizedTop, normalizedRight, normalizedBottom)
        }
    }

    private data class Letterbox(
        val scale: Float,
        val padX: Int,
        val padY: Int,
        val newWidth: Int,
        val newHeight: Int,
    ) {
        companion object {
            fun fit(pageWidth: Int, pageHeight: Int, inputSize: Int): Letterbox {
                val safeWidth = pageWidth.coerceAtLeast(1)
                val safeHeight = pageHeight.coerceAtLeast(1)
                val scale = min(
                    inputSize / safeWidth.toFloat(),
                    inputSize / safeHeight.toFloat(),
                )
                val newWidth = (safeWidth * scale).toInt().coerceAtLeast(1)
                val newHeight = (safeHeight * scale).toInt().coerceAtLeast(1)
                return Letterbox(
                    scale = scale,
                    padX = (inputSize - newWidth) / 2,
                    padY = (inputSize - newHeight) / 2,
                    newWidth = newWidth,
                    newHeight = newHeight,
                )
            }
        }
    }

    companion object {
        private const val TAG = "KomihoPanel"
        private const val MODEL = "manga_panel_detector_int8.tflite"
        private const val LETTERBOX_PAD = 114
        private const val CONFIDENCE_THRESHOLD = 0.25f
        private const val NMS_IOU = 0.35f
        private const val OVERLAP_FRACTION = 0.40f
        private const val CONTAINMENT_THRESHOLD = 0.6f
        private const val CONTAINER_AREA_RATIO = 1.6f
        private const val BACKGROUND_BOX_AREA = 0.75f
        private const val MIN_PANEL_AREA = 0.008f
        private const val CLASS_PANEL = 0
        private const val CLASS_TEXT = 1

        fun tryCreate(context: Context): TflitePanelDetector? {
            return runCatching {
                val bytes = context.assets.open(MODEL).use { it.readBytes() }
                val model = ByteBuffer.allocateDirect(bytes.size)
                    .order(ByteOrder.nativeOrder())
                    .put(bytes)
                    .apply { rewind() }

                val options = Interpreter.Options().also { it.setNumThreads(4) }
                val interpreter = Interpreter(model, options)
                try {
                    TflitePanelDetector(interpreter)
                } catch (error: Throwable) {
                    // init 校验失败时构造器没拿到对象，必须自己关掉原生解释器。
                    runCatching { interpreter.close() }
                    throw error
                }
            }.getOrElse { error ->
                DiagLog.e(TAG, "model load failed; panel mode disabled", error)
                null
            }
        }
    }
}
