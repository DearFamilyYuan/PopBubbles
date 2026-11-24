package com.alair.popbubbles

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.media.AudioAttributes
import android.media.SoundPool
import android.speech.tts.TextToSpeech
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * Bubble-popping game.
 *
 * Design goals for kids under 5:
 *  - no bombs, no lives, no losing: nothing can "go wrong"
 *  - huge bubbles, popping happens on any drag OR a simple tap (generous
 *    hit box outside the visible circle), so random mashing still feels great
 *  - every pop gives particles + sound + vibration
 *  - special bubbles: 10 animal faces (cat/dog/duck/sheep/cow/pig/chicken/
 *    horse/bird/frog) play a synthesized animal sound, number
 *    bubbles say the number aloud in the system language (words live in
 *    values/values-zh; TextToSpeech, degrading to pitched pops)
 *  - shadow bubbles drift faster but are just as safe to pop
 *  - a 10-minute session timer ends play on its own; MainActivity loops a
 *    gentle voice reminder afterward (screen-time management for parents)
 */
class GameView(context: Context) : View(context), Choreographer.FrameCallback {

    private class Bubble(
        var x: Float, var y: Float, var vx: Float, val vy: Float,
        val r: Float, val kind: Int, val color: Int,
        val animal: Int, val number: Int,
        val wobPhase: Float, val wobAmp: Float, val wobSpeed: Float,
        var wobX: Float = 0f
    )

    private class Particle(
        var x: Float, var y: Float, var vx: Float, var vy: Float,
        val size: Float, val color: Int, var life: Float, val maxLife: Float
    )

    private class Ring(
        var x: Float, var y: Float, val r0: Float,
        var life: Float, val maxLife: Float, val color: Int
    )

    private class FloatText(
        var x: Float, var y: Float, var life: Float,
        val text: String, val color: Int
    )

    private val density = resources.displayMetrics.density

    // bubble body colors: bright, saturated, kid-friendly
    private val palette = intArrayOf(
        0xFFEF5350.toInt(), // red
        0xFFFF7043.toInt(), // orange
        0xFFFFEE58.toInt(), // yellow
        0xFF66BB6A.toInt(), // green
        0xFF26C6DA.toInt(), // cyan
        0xFF42A5F5.toInt(), // blue
        0xFFAB47BC.toInt(), // purple
        0xFFEC407A.toInt()  // pink
    )

    private val bubbles = mutableListOf<Bubble>()
    private val particles = mutableListOf<Particle>()
    private val rings = mutableListOf<Ring>()
    private val floatTexts = mutableListOf<FloatText>()
    private val pointerLast = HashMap<Int, FloatArray>()

    private var score = 0
    private var spawnTimer = 0f
    private var timeSec = 0f
    private var running = false
    private var paused = false
    private var lastFrame = 0L

    // play-time budget for this launch; only ticks while actually playing
    private var remainingSec = TOTAL_PLAY_SEC
    private var timeUp = false

    /** Invoked exactly once when the 10 minutes run out (main thread). */
    var onTimeUp: (() -> Unit)? = null

    /** True once the play budget is exhausted (screen is frozen on the notice). */
    val isTimeUp: Boolean
        get() = timeUp

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        color = 0x44000000
    }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        color = 0x66FFFFFF
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 64f * density
        setShadowLayer(6f * density, 0f, 3f * density, 0x66000000)
    }
    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
        setShadowLayer(4f * density, 0f, 2f * density, 0x66000000)
    }
    private val timerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF01579B.toInt()
        textSize = 64f * density
        textAlign = Paint.Align.RIGHT
        setShadowLayer(6f * density, 0f, 3f * density, 0x44000000)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xDDFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
        textSize = 44f * density
        setShadowLayer(4f * density, 0f, 2f * density, 0x66000000)
    }
    private var bgPaint = Paint()

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()
    private var popSoundId = 0
    private var cheerSoundId = 0
    private val animalSoundIds = IntArray(ANIMAL_COUNT)
    private var soundLoaded = false

    /** Ensures the very first spawn batch contains an animal bubble. */
    private var animalSeen = false

    /** Speaks the number on number bubbles; null until (and unless) TTS is up. */
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    init {
        // Long-press must be swallowed: no context menu, no text selection popups.
        isLongClickable = true
        setOnLongClickListener { true }
        // Tell the framework we handle touch so taps never fall through.
        isClickable = true
        popSoundId = soundPool.load(context, R.raw.pop, 1)
        cheerSoundId = soundPool.load(context, R.raw.cheer, 1)
        animalSoundIds[ANIMAL_CAT] = soundPool.load(context, R.raw.meow, 1)
        animalSoundIds[ANIMAL_DOG] = soundPool.load(context, R.raw.bark, 1)
        animalSoundIds[ANIMAL_DUCK] = soundPool.load(context, R.raw.quack, 1)
        animalSoundIds[ANIMAL_SHEEP] = soundPool.load(context, R.raw.baa, 1)
        animalSoundIds[ANIMAL_COW] = soundPool.load(context, R.raw.moo, 1)
        animalSoundIds[ANIMAL_PIG] = soundPool.load(context, R.raw.oink, 1)
        animalSoundIds[ANIMAL_CHICKEN] = soundPool.load(context, R.raw.cluck, 1)
        animalSoundIds[ANIMAL_HORSE] = soundPool.load(context, R.raw.neigh, 1)
        animalSoundIds[ANIMAL_BIRD] = soundPool.load(context, R.raw.chirp, 1)
        animalSoundIds[ANIMAL_FROG] = soundPool.load(context, R.raw.croak, 1)
        soundPool.setOnLoadCompleteListener { _, _, status -> soundLoaded = status == 0 }
        tts = TextToSpeech(context) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
        }
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        lastFrame = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
        tts?.shutdown()
        tts = null
        ttsReady = false
        super.onDetachedFromWindow()
    }

    fun onPauseGame() {
        paused = true
    }

    fun onResumeGame() {
        if (!isAttachedToWindow) return
        paused = false
        lastFrame = 0L
    }

    // ---------------------------------------------------------------- game loop

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        if (lastFrame == 0L) lastFrame = frameTimeNanos
        var dt = (frameTimeNanos - lastFrame) / 1_000_000_000f
        lastFrame = frameTimeNanos
        if (dt > 0.05f) dt = 0.05f // clamp so a stall never teleports bubbles
        if (dt < 0f) dt = 0f
        if (!paused && !timeUp) update(dt)
        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun update(dt: Float) {
        // count down first: stops exactly at 0, then flips into the time-up state
        remainingSec -= dt
        if (remainingSec <= 0f) {
            remainingSec = 0f
            if (!timeUp) {
                timeUp = true
                post { onTimeUp?.invoke() }
            }
            return
        }

        timeSec += dt
        val h = height.toFloat()
        val w = width.toFloat()
        if (w <= 0f || h <= 0f) return

        spawnTimer -= dt
        if (spawnTimer <= 0f) {
            spawnBatch(w, h)
            spawnTimer = 0.6f + Random.nextFloat() * 0.5f
        }

        val bit = bubbles.iterator()
        while (bit.hasNext()) {
            val b = bit.next()
            b.y -= b.vy * dt
            b.x += b.vx * dt
            // gentle side-to-side drift
            b.wobX = sin(timeSec * b.wobSpeed + b.wobPhase) * b.wobAmp
            // bounce off the walls instead of escaping sideways
            if (b.x - b.r < 0f && b.vx < 0f) b.vx = -b.vx
            if (b.x + b.r > w && b.vx > 0f) b.vx = -b.vx
            if (b.y + b.r < 0f) bit.remove()
        }

        val pit = particles.iterator()
        while (pit.hasNext()) {
            val p = pit.next()
            p.vy += h * 1.4f * dt
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.life -= dt
            if (p.life <= 0f) pit.remove()
        }

        val rit = rings.iterator()
        while (rit.hasNext()) {
            val r = rit.next()
            r.life -= dt
            if (r.life <= 0f) rit.remove()
        }

        val fit = floatTexts.iterator()
        while (fit.hasNext()) {
            val t = fit.next()
            t.y -= 80f * density * dt
            t.life -= dt
            if (t.life <= 0f) fit.remove()
        }
    }

    private fun spawnBatch(w: Float, h: Float) {
        val count = 1 + Random.nextInt(3)
        repeat(count) {
            if (bubbles.size >= MAX_BUBBLES) return@repeat
            val base = minOf(w, h)
            var kind = pickKind()
            // The very first bubble batch always includes an animal, so kids
            // meet one the moment the game starts.
            if (!animalSeen) {
                kind = KIND_ANIMAL
                animalSeen = true
            }
            val r = base * (0.10f + Random.nextFloat() * 0.05f)
            val animal = Random.nextInt(ANIMAL_COUNT)
            val color = when (kind) {
                KIND_ANIMAL -> ANIMAL_COLORS[animal]
                KIND_SHADOW -> 0xFF37474F.toInt()
                else -> palette[Random.nextInt(palette.size)]
            }
            val speed = h * (0.09f + Random.nextFloat() * 0.08f)
            val vy = if (kind == KIND_SHADOW) speed * 1.45f else speed
            bubbles += Bubble(
                x = w * (0.14f + Random.nextFloat() * 0.72f),
                y = h + r * 1.5f,
                vx = (Random.nextFloat() - 0.5f) * w * 0.12f,
                vy = vy,
                r = r,
                kind = kind,
                color = color,
                animal = animal,
                number = 1 + Random.nextInt(10),
                wobPhase = Random.nextFloat() * Math.PI.toFloat() * 2f,
                wobAmp = w * (0.02f + Random.nextFloat() * 0.03f),
                wobSpeed = 1.5f + Random.nextFloat() * 1.5f
            )
        }
    }

    private fun pickKind(): Int {
        val roll = Random.nextInt(100)
        return when {
            roll < 20 -> KIND_NORMAL
            roll < 30 -> KIND_SHADOW
            roll < 85 -> KIND_ANIMAL // animals are the star: 55%
            else -> KIND_NUMBER
        }
    }

    // ---------------------------------------------------------------- popping

    /** Pop every bubble under (x, y): a bare tap counts, generous hit box. */
    private fun popAt(x: Float, y: Float) {
        val it = bubbles.iterator()
        while (it.hasNext()) {
            val b = it.next()
            if (hypot(x - (b.x + b.wobX), y - b.y) <= b.r + TOUCH_SLOP_DP * density) {
                it.remove()
                popBubble(b)
            }
        }
    }

    /** A moving finger pops along its whole path. */
    private fun popSegment(x1: Float, y1: Float, x2: Float, y2: Float) {
        val slop = TOUCH_SLOP_DP * density
        val it = bubbles.iterator()
        while (it.hasNext()) {
            val b = it.next()
            if (segCircle(x1, y1, x2, y2, b.x + b.wobX, b.y, b.r + slop)) {
                it.remove()
                popBubble(b)
            }
        }
    }

    private fun popBubble(b: Bubble) {
        score++
        val bx = b.x + b.wobX
        rings += Ring(bx, b.y, b.r, RING_LIFE, RING_LIFE, b.color)
        // burst of bubble-colored confetti
        repeat(14) {
            val ang = Random.nextFloat() * (Math.PI * 2).toFloat()
            val spd = (0.6f + Random.nextFloat() * 1.4f) * b.r * 4f
            particles += Particle(
                x = bx, y = b.y,
                vx = cos(ang) * spd,
                vy = sin(ang) * spd,
                size = b.r * (0.07f + Random.nextFloat() * 0.10f),
                color = if (it % 4 == 0) Color.WHITE else b.color,
                life = 0.7f + Random.nextFloat() * 0.5f,
                maxLife = 1.2f
            )
        }
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        when (b.kind) {
            KIND_ANIMAL -> playAnimal(b.animal)
            KIND_NUMBER -> {
                playPop(0.75f + b.number * 0.05f)
                speakNumber(b.number)
                floatTexts += FloatText(
                    bx, b.y, 1.2f, b.number.toString(),
                    palette[(b.number - 1) % palette.size]
                )
            }
            KIND_SHADOW -> playPop(0.6f)
            else -> playPop(0.9f + Random.nextFloat() * 0.3f)
        }
        if (score % 10 == 0) {
            performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            if (soundLoaded) soundPool.play(cheerSoundId, 0.8f, 0.8f, 1, 0, 1f)
        }
    }

    private fun playPop(pitch: Float) {
        if (soundLoaded) soundPool.play(popSoundId, 0.9f, 0.9f, 1, 0, pitch)
    }

    private fun playAnimal(animal: Int) {
        if (soundLoaded && animal in animalSoundIds.indices) {
            soundPool.play(animalSoundIds[animal], 1f, 1f, 1, 0, 1f)
        }
    }

    private fun speakNumber(n: Int) {
        val engine = tts
        if (!ttsReady || engine == null || n !in 1..NUMBER_RES.size) return
        // The word itself comes from res (values / values-zh), so it follows
        // the system / per-app language automatically.
        val word = resources.getString(NUMBER_RES[n - 1])
        // TTS is not a resource system: it must be told which voice to use.
        // Follow the system language; if the engine has no data for it,
        // fall back to the other language; with no usable voice at all stay
        // silent (the pitched pop already played).
        val zh = Locale.getDefault().language.equals("zh", ignoreCase = true)
        val wanted = if (zh) Locale.CHINA else Locale.US
        val fallback = if (zh) Locale.US else Locale.CHINA
        val chosen = when {
            engine.isLanguageAvailable(wanted) >= 0 -> wanted
            engine.isLanguageAvailable(fallback) >= 0 -> fallback
            else -> return
        }
        engine.language = chosen
        engine.speak(word, TextToSpeech.QUEUE_ADD, null, "pop$n")
    }

    private fun segCircle(
        x1: Float, y1: Float, x2: Float, y2: Float,
        cx: Float, cy: Float, r: Float
    ): Boolean {
        val dx = x2 - x1
        val dy = y2 - y1
        val len2 = dx * dx + dy * dy
        val t = if (len2 <= 0f) 0f else ((cx - x1) * dx + (cy - y1) * dy) / len2
        val clamped = if (t < 0f) 0f else if (t > 1f) 1f else t
        val px = x1 + clamped * dx
        val py = y1 + clamped * dy
        return hypot(cx - px, cy - py) <= r
    }

    // ---------------------------------------------------------------- touch

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = event.actionIndex
                val id = event.getPointerId(i)
                val x = event.getX(i)
                val y = event.getY(i)
                pointerLast[id] = floatArrayOf(x, y)
                // A bare tap on a bubble counts as a pop (easiest for small kids).
                popAt(x, y)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val id = event.getPointerId(i)
                    val nx = event.getX(i)
                    val ny = event.getY(i)
                    val last = pointerLast[id]
                    if (last == null) {
                        pointerLast[id] = floatArrayOf(nx, ny)
                        continue
                    }
                    if (hypot(nx - last[0], ny - last[1]) > 2f * density) {
                        popSegment(last[0], last[1], nx, ny)
                        last[0] = nx
                        last[1] = ny
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                pointerLast.remove(event.getPointerId(event.actionIndex))
            }
            MotionEvent.ACTION_CANCEL -> pointerLast.clear()
        }
        return true
    }

    // ---------------------------------------------------------------- rendering

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        drawBackground(canvas, w, h)

        for (b in bubbles) drawBubble(canvas, b)
        drawRings(canvas)
        drawParticles(canvas)
        drawFloatTexts(canvas)
        drawScore(canvas)
        drawTimer(canvas, w)

        if (paused) {
            canvas.drawColor(0x55000000)
        }
        if (timeUp) {
            canvas.drawColor(0x99000000)
            canvas.drawText("Time's Up!", w / 2f, h / 2f, hintPaint)
        }
    }

    /** Countdown in the top-right corner; turns red and blinks near the end. */
    private fun drawTimer(canvas: Canvas, w: Int) {
        val total = remainingSec.coerceAtLeast(0f).toInt()
        val text = String.format(Locale.US, "%d:%02d", total / 60, total % 60)
        timerPaint.color = when {
            remainingSec <= 60f ->
                if ((remainingSec * 2).toInt() % 2 == 0) 0xFFD32F2F.toInt() else 0x33D32F2F
            remainingSec <= 300f -> 0xFFF57F17.toInt()
            else -> 0xFF01579B.toInt()
        }
        val pad = 24f * density
        canvas.drawText(text, w - pad, pad + timerPaint.textSize, timerPaint)
    }

    private fun drawBackground(canvas: Canvas, w: Int, h: Int) {
        val shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            resources.getColor(R.color.sky_top), resources.getColor(R.color.sky_bottom),
            Shader.TileMode.CLAMP
        )
        bgPaint.shader = shader
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
        bgPaint.shader = null
    }

    private fun drawBubble(canvas: Canvas, b: Bubble) {
        val bx = b.x + b.wobX
        canvas.save()
        canvas.translate(bx, b.y)

        // body: translucent sphere with a soft glow toward the top-left
        fillPaint.shader = android.graphics.RadialGradient(
            -b.r * 0.3f, -b.r * 0.35f, b.r * 1.4f,
            lighten(b.color), b.color, Shader.TileMode.CLAMP
        )
        fillPaint.alpha = if (b.kind == KIND_SHADOW) 0xF0 else 0xD8
        canvas.drawCircle(0f, 0f, b.r, fillPaint)
        fillPaint.shader = null
        fillPaint.alpha = 255

        // rim + highlight read as "soap bubble"
        canvas.drawCircle(0f, 0f, b.r, rimPaint)
        canvas.drawCircle(0f, 0f, b.r, strokePaint)
        fillPaint.color = 0x66FFFFFF
        canvas.drawOval(
            RectF(-b.r * 0.55f, -b.r * 0.65f, -b.r * 0.05f, -b.r * 0.30f), fillPaint
        )

        when (b.kind) {
            KIND_ANIMAL -> drawAnimalFace(canvas, b.r, b.animal)
            KIND_NUMBER -> drawNumber(canvas, b.r, b.number)
        }

        canvas.restore()
    }

    /**
     * Distinct cartoon face per animal (fixed body color + silhouette
     * features) so kids can tell all ten species apart at a glance.
     */
    private fun drawAnimalFace(canvas: Canvas, r: Float, animal: Int) {
        when (animal) {
            ANIMAL_CAT -> {
                // pointy ears
                fillPaint.color = 0xFFF57C00.toInt()
                tri(canvas, -r * 0.78f, -r * 0.40f, -r * 0.58f, -r * 0.98f, -r * 0.16f, -r * 0.68f)
                tri(canvas, r * 0.78f, -r * 0.40f, r * 0.58f, -r * 0.98f, r * 0.16f, -r * 0.68f)
                eyes(canvas, r)
                smileMouth(canvas, r)
                // whiskers
                arcPaint.strokeWidth = r * 0.05f
                arcPaint.color = 0xDD263238.toInt()
                canvas.drawLine(-r * 0.94f, -r * 0.06f, -r * 0.46f, -r * 0.02f, arcPaint)
                canvas.drawLine(-r * 0.94f, r * 0.10f, -r * 0.46f, r * 0.10f, arcPaint)
                canvas.drawLine(-r * 0.90f, r * 0.26f, -r * 0.46f, r * 0.20f, arcPaint)
                canvas.drawLine(r * 0.94f, -r * 0.06f, r * 0.46f, -r * 0.02f, arcPaint)
                canvas.drawLine(r * 0.94f, r * 0.10f, r * 0.46f, r * 0.10f, arcPaint)
                canvas.drawLine(r * 0.90f, r * 0.26f, r * 0.46f, r * 0.20f, arcPaint)
                blush(canvas, r, y = 0.34f)
            }

            ANIMAL_DOG -> {
                // floppy ears hanging at the sides
                fillPaint.color = 0xFF5D4037.toInt()
                canvas.drawOval(RectF(-r * 0.98f, -r * 0.60f, -r * 0.52f, r * 0.30f), fillPaint)
                canvas.drawOval(RectF(r * 0.52f, -r * 0.60f, r * 0.98f, r * 0.30f), fillPaint)
                eyes(canvas, r, dy = -0.20f)
                // dark nose, philtrum and mouth
                fillPaint.color = 0xFF263238.toInt()
                canvas.drawOval(RectF(-r * 0.16f, -r * 0.04f, r * 0.16f, r * 0.22f), fillPaint)
                arcPaint.strokeWidth = r * 0.07f
                arcPaint.color = 0xDD263238.toInt()
                canvas.drawLine(0f, r * 0.22f, 0f, r * 0.34f, arcPaint)
                canvas.drawArc(RectF(-r * 0.26f, r * 0.18f, r * 0.26f, r * 0.50f), 30f, 120f, false, arcPaint)
            }

            ANIMAL_DUCK -> {
                eyes(canvas, r, dy = -0.30f, gap = 0.34f)
                // flat orange beak with a mouth line
                fillPaint.color = 0xFFFF8F00.toInt()
                canvas.drawOval(RectF(-r * 0.42f, 0f, r * 0.42f, r * 0.34f), fillPaint)
                arcPaint.strokeWidth = r * 0.05f
                arcPaint.color = 0xE66D4C00.toInt()
                canvas.drawOval(RectF(-r * 0.42f, 0f, r * 0.42f, r * 0.34f), arcPaint)
                canvas.drawLine(-r * 0.36f, r * 0.17f, r * 0.36f, r * 0.17f, arcPaint)
            }

            ANIMAL_SHEEP -> {
                // fluffy wool over the head (white circles with grey outline)
                fillPaint.color = 0xFFFFFFFF.toInt()
                arcPaint.strokeWidth = r * 0.05f
                arcPaint.color = 0xFFB0BEC5.toInt()
                canvas.drawCircle(-r * 0.45f, -r * 0.60f, r * 0.30f, fillPaint)
                canvas.drawCircle(-r * 0.45f, -r * 0.60f, r * 0.30f, arcPaint)
                canvas.drawCircle(0f, -r * 0.76f, r * 0.32f, fillPaint)
                canvas.drawCircle(0f, -r * 0.76f, r * 0.32f, arcPaint)
                canvas.drawCircle(r * 0.45f, -r * 0.60f, r * 0.30f, fillPaint)
                canvas.drawCircle(r * 0.45f, -r * 0.60f, r * 0.30f, arcPaint)
                eyes(canvas, r, dy = -0.08f, gap = 0.30f)
                smileMouth(canvas, r)
                blush(canvas, r, y = 0.24f)
            }

            ANIMAL_COW -> {
                // black patch + horns
                fillPaint.color = 0xFF37474F.toInt()
                canvas.drawOval(RectF(r * 0.10f, -r * 0.88f, r * 0.80f, -r * 0.34f), fillPaint)
                fillPaint.color = 0xFFD7CCC8.toInt()
                canvas.drawCircle(-r * 0.66f, -r * 0.74f, r * 0.14f, fillPaint)
                canvas.drawCircle(r * 0.66f, -r * 0.74f, r * 0.14f, fillPaint)
                eyes(canvas, r, dy = -0.28f, gap = 0.34f)
                // pink muzzle with nostrils
                fillPaint.color = 0xFFF8BBD0.toInt()
                canvas.drawOval(RectF(-r * 0.52f, r * 0.02f, r * 0.52f, r * 0.58f), fillPaint)
                fillPaint.color = 0xFF263238.toInt()
                canvas.drawOval(RectF(-r * 0.30f, r * 0.18f, -r * 0.14f, r * 0.34f), fillPaint)
                canvas.drawOval(RectF(r * 0.14f, r * 0.18f, r * 0.30f, r * 0.34f), fillPaint)
            }

            ANIMAL_PIG -> {
                // ears
                fillPaint.color = 0xFFEC407A.toInt()
                tri(canvas, -r * 0.80f, -r * 0.42f, -r * 0.52f, -r * 0.95f, -r * 0.14f, -r * 0.66f)
                tri(canvas, r * 0.80f, -r * 0.42f, r * 0.52f, -r * 0.95f, r * 0.14f, -r * 0.66f)
                eyes(canvas, r, dy = -0.24f)
                // big snout with nostrils
                fillPaint.color = 0xFFD81B60.toInt()
                canvas.drawOval(RectF(-r * 0.40f, r * 0.02f, r * 0.40f, r * 0.44f), fillPaint)
                fillPaint.color = 0xFF263238.toInt()
                canvas.drawOval(RectF(-r * 0.24f, r * 0.15f, -r * 0.10f, r * 0.31f), fillPaint)
                canvas.drawOval(RectF(r * 0.10f, r * 0.15f, r * 0.24f, r * 0.31f), fillPaint)
            }

            ANIMAL_CHICKEN -> {
                // red comb
                fillPaint.color = 0xFFE53935.toInt()
                canvas.drawCircle(-r * 0.26f, -r * 0.82f, r * 0.16f, fillPaint)
                canvas.drawCircle(0f, -r * 0.92f, r * 0.17f, fillPaint)
                canvas.drawCircle(r * 0.26f, -r * 0.82f, r * 0.16f, fillPaint)
                eyes(canvas, r, dy = -0.18f, gap = 0.30f)
                // orange beak + wattle
                fillPaint.color = 0xFFFF8F00.toInt()
                tri(canvas, 0f, r * 0.46f, -r * 0.24f, r * 0.08f, r * 0.24f, r * 0.08f)
                fillPaint.color = 0xFFE53935.toInt()
                canvas.drawCircle(0f, r * 0.58f, r * 0.10f, fillPaint)
            }

            ANIMAL_HORSE -> {
                // ears + dark mane across the top
                fillPaint.color = 0xFF6D4C41.toInt()
                tri(canvas, -r * 0.74f, -r * 0.48f, -r * 0.58f, -r * 0.96f, -r * 0.26f, -r * 0.72f)
                tri(canvas, r * 0.74f, -r * 0.48f, r * 0.58f, -r * 0.96f, r * 0.26f, -r * 0.72f)
                fillPaint.color = 0xFF3E2723.toInt()
                canvas.drawOval(RectF(-r * 0.30f, -r * 0.96f, r * 0.30f, -r * 0.58f), fillPaint)
                eyes(canvas, r, dy = -0.16f, gap = 0.36f)
                // long light muzzle with nostrils
                fillPaint.color = 0xFFD7CCC8.toInt()
                canvas.drawOval(RectF(-r * 0.40f, r * 0.12f, r * 0.40f, r * 0.66f), fillPaint)
                fillPaint.color = 0xFF263238.toInt()
                canvas.drawOval(RectF(-r * 0.24f, r * 0.28f, -r * 0.10f, r * 0.42f), fillPaint)
                canvas.drawOval(RectF(r * 0.10f, r * 0.28f, r * 0.24f, r * 0.42f), fillPaint)
            }

            ANIMAL_BIRD -> {
                eyes(canvas, r, dy = -0.18f, gap = 0.34f, size = 0.10f)
                // small pointy beak
                fillPaint.color = 0xFFFF8F00.toInt()
                tri(canvas, 0f, r * 0.42f, -r * 0.20f, r * 0.06f, r * 0.20f, r * 0.06f)
                blush(canvas, r, y = 0.06f)
            }

            ANIMAL_FROG -> {
                // big eyes sitting on top of the head
                fillPaint.color = 0xFFFFFFFF.toInt()
                canvas.drawCircle(-r * 0.45f, -r * 0.62f, r * 0.30f, fillPaint)
                canvas.drawCircle(r * 0.45f, -r * 0.62f, r * 0.30f, fillPaint)
                fillPaint.color = 0xFF263238.toInt()
                canvas.drawCircle(-r * 0.42f, -r * 0.60f, r * 0.13f, fillPaint)
                canvas.drawCircle(r * 0.42f, -r * 0.60f, r * 0.13f, fillPaint)
                // wide smile
                arcPaint.strokeWidth = r * 0.10f
                arcPaint.color = 0xDD263238.toInt()
                canvas.drawArc(RectF(-r * 0.62f, -r * 0.20f, r * 0.62f, r * 0.50f), 20f, 140f, false, arcPaint)
            }
        }
    }

    private fun tri(
        canvas: Canvas,
        x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float
    ) {
        val p = Path()
        p.moveTo(x1, y1)
        p.lineTo(x2, y2)
        p.lineTo(x3, y3)
        p.close()
        canvas.drawPath(p, fillPaint)
    }

    private fun eyes(
        canvas: Canvas, r: Float,
        dy: Float = -0.15f, gap: Float = 0.32f, size: Float = 0.09f
    ) {
        fillPaint.color = 0xFF263238.toInt()
        canvas.drawCircle(-r * gap, r * dy, r * size, fillPaint)
        canvas.drawCircle(r * gap, r * dy, r * size, fillPaint)
    }

    private fun smileMouth(canvas: Canvas, r: Float) {
        arcPaint.strokeWidth = r * 0.09f
        arcPaint.color = 0xDD263238.toInt()
        canvas.drawArc(
            RectF(-r * 0.34f, -r * 0.10f, r * 0.34f, r * 0.42f), 30f, 120f, false, arcPaint
        )
    }

    private fun blush(canvas: Canvas, r: Float, y: Float) {
        fillPaint.color = 0x55FF8A80
        canvas.drawCircle(-r * 0.58f, r * y, r * 0.12f, fillPaint)
        canvas.drawCircle(r * 0.58f, r * y, r * 0.12f, fillPaint)
    }

    private fun drawNumber(canvas: Canvas, r: Float, n: Int) {
        numberPaint.textSize = r * 1.05f
        val ty = numberPaint.descent() + numberPaint.ascent()
        canvas.drawText(n.toString(), 0f, -ty / 2f, numberPaint)
    }

    private fun drawRings(canvas: Canvas) {
        for (ring in rings) {
            val progress = 1f - ring.life / ring.maxLife
            arcPaint.strokeWidth = (4f - 3f * progress) * density
            arcPaint.color = ring.color
            arcPaint.alpha = ((ring.life / ring.maxLife) * 200).toInt()
            canvas.drawCircle(ring.x, ring.y, ring.r0 * (1f + progress * 1.6f), arcPaint)
        }
        arcPaint.alpha = 255
    }

    private fun drawParticles(canvas: Canvas) {
        for (p in particles) {
            val a = (p.life / p.maxLife).coerceIn(0f, 1f)
            fillPaint.color = p.color
            fillPaint.alpha = (a * 255).toInt()
            canvas.drawCircle(p.x, p.y, p.size * (0.5f + a * 0.5f), fillPaint)
        }
        fillPaint.alpha = 255
    }

    private fun drawFloatTexts(canvas: Canvas) {
        for (t in floatTexts) {
            numberPaint.textSize = 72f * density
            numberPaint.alpha = ((t.life / 1.2f).coerceIn(0f, 1f) * 255).toInt()
            canvas.drawText(t.text, t.x, t.y, numberPaint)
        }
        numberPaint.alpha = 255
    }

    private fun drawScore(canvas: Canvas) {
        val pad = 24f * density
        canvas.drawText(score.toString(), pad, pad + textPaint.textSize, textPaint)
    }

    private fun lighten(color: Int): Int {
        val r = (Color.red(color) + 70).coerceAtMost(255)
        val g = (Color.green(color) + 70).coerceAtMost(255)
        val b = (Color.blue(color) + 70).coerceAtMost(255)
        return Color.rgb(r, g, b)
    }

    private companion object {
        const val RING_LIFE = 0.35f

        /** Play budget per launch: 10 minutes. */
        const val TOTAL_PLAY_SEC = 10f * 60f

        /** Extra hit-box padding around every bubble (dp). */
        const val TOUCH_SLOP_DP = 24f

        /** Never let more than this many bubbles on screen. */
        const val MAX_BUBBLES = 8

        const val KIND_NORMAL = 0
        const val KIND_SHADOW = 1
        const val KIND_ANIMAL = 2
        const val KIND_NUMBER = 3

        const val ANIMAL_CAT = 0
        const val ANIMAL_DOG = 1
        const val ANIMAL_DUCK = 2
        const val ANIMAL_SHEEP = 3
        const val ANIMAL_COW = 4
        const val ANIMAL_PIG = 5
        const val ANIMAL_CHICKEN = 6
        const val ANIMAL_HORSE = 7
        const val ANIMAL_BIRD = 8
        const val ANIMAL_FROG = 9
        const val ANIMAL_COUNT = 10

        /** Fixed body color per animal, so each species is recognizable. */
        val ANIMAL_COLORS = intArrayOf(
            0xFFFF9800.toInt(), // cat: orange
            0xFF8D6E63.toInt(), // dog: brown
            0xFFFFEE58.toInt(), // duck: yellow
            0xFFF5F5F5.toInt(), // sheep: white
            0xFFF5F5F5.toInt(), // cow: white
            0xFFF48FB1.toInt(), // pig: pink
            0xFFFFE0B2.toInt(), // chicken: cream
            0xFFA1887F.toInt(), // horse: taupe
            0xFF4FC3F7.toInt(), // bird: sky blue
            0xFF66BB6A.toInt()  // frog: green
        )

        /** Number-bubble words; localized through values/values-zh strings. */
        val NUMBER_RES = intArrayOf(
            R.string.num_1, R.string.num_2, R.string.num_3, R.string.num_4, R.string.num_5,
            R.string.num_6, R.string.num_7, R.string.num_8, R.string.num_9, R.string.num_10
        )
    }
}
