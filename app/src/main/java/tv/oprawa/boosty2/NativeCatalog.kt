package tv.oprawa.boosty2

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import org.json.JSONArray
import org.json.JSONException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.*

/** Opaque screen from the first draw. Nothing is rendered by the page underneath. */
@SuppressLint("ViewConstructor")
internal class NativeCatalog(context: Context) : View(context) {
    // Deliberately detached from the view. Never retain layouts, artwork URLs or bitmaps on the back stack.
    class Snapshot internal constructor(
        internal val section: Int,
        internal val entries: List<Library.Entry>,
        internal val videos: BooleanArray,
        internal val anchor: CatalogFocus.Anchor,
        internal val scroll: Float,
        internal val ended: Boolean,
        internal val direct: Boolean
    )

    private class Card(val entry: Library.Entry, val video: Boolean,
                       val cover: String, val avatar: String) {
        val tone = tones[Math.floorMod(entry.author.hashCode(), tones.size)]
        val initials = entry.author.trim().split(' ').filter(String::isNotEmpty).take(2)
            .joinToString("") { it.substring(0, it.offsetByCodePoints(0, 1)) }.uppercase(Locale.ROOT)
        var line: StaticLayout? = null
        var featured: StaticLayout? = null
    }

    private var artPaused = false
    private val art = Artwork { if (!artPaused && !away) postInvalidateOnAnimation() }
    private val focus = CatalogFocus()
    // Author pages often omit the per-post avatar already shown in subscriptions.
    private val avatars = android.util.LruCache<String,String>(120)
    private val covers = android.util.LruCache<String,String>(240)
    private var cards = emptyList<Card>()
    private var section = HOME
    private var state = "loading"
    private var direct = false
    private var away = false
    private var rail = 0f
    private var live = false
    private var liveFocus = false
    private val shelfShade = LinearGradient(848f,0f,960f,0f,Color.TRANSPARENT,BG,Shader.TileMode.CLAMP)
    private val shift get() = RailMotion.shift(rail) * resources.displayMetrics.density / scale

    fun slide(amount: Float) {
        if (rail == amount) return
        rail = amount
        if (visibility == VISIBLE) invalidate()
    }
    fun setLive(available: Boolean) {
        if (section != AUTHOR || live == available) return
        live = available
        if (!live) liveFocus = false
        repaint()
    }
    fun onLive() = live && liveFocus && section == AUTHOR
    fun authorLabel(): String = cards.firstOrNull()?.entry?.author.orEmpty()
    private var scroll = 0f
    private var scale = 1f
    private var left = 0f
    private var top = 0f
    private var rev = 0
    private var touched = -1
    private var tap: Runnable? = null
    private var slow = false
    private val delayed = Runnable {
        if (state == "loading") {
            slow = true
            repaint()
        }
    }
    private val brand = BitmapFactory.decodeResource(resources, R.drawable.boosty_square)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val font = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val mask = Path()
    private val dest = RectF()
    private val source = Rect()
    private val textureMatrix = Matrix()
    private val textureSource = RectF()
    private val labels = LabelCache()
    private val triangle = Path().apply {
        moveTo(-4f,-6f); lineTo(6f,0f); lineTo(-4f,6f); close()
    }
    private val heroShade = LinearGradient(295f,0f,699f,0f,
        intArrayOf(PANEL,PANEL,0xa31c1f23.toInt(),0x001c1f23),
        floatArrayOf(0f,.26f,.57f,1f), Shader.TileMode.CLAMP)
    private val clock = SimpleDateFormat("HH:mm", Locale.ROOT)
    private var time = ""
    private val updateTime = object : Runnable {
        override fun run() {
            if (!isShown || artPaused) return
            time = clock.format(Date())
            invalidate()
            postDelayed(this, 60000 - System.currentTimeMillis() % 60000)
        }
    }
    private val hero get() = focus.hero
    private val hasFooter get() = cards.isNotEmpty() && section != POST &&
        (if (direct) state == "retry" else state != "end" && section != SUBS)
    private val autoPage get() = direct && section != POST && (state == "ready" || state == "more")
    private val first get() = if (hero) 1 else 0
    private val person get() = section == SUBS
    private val step get() = if (person) 211f else 222f
    private val gridY get() = if (hero) 298f else 100f
    private val footerY get() = gridY + ((cards.size - first + focus.columns - 1) / focus.columns) * step
    private val cardWidth get() = if (person) 198f else 268f
    private val stride get() = if (person) 213f else 286f
    private val heroHeight get() = if (section == POST && cards.size == 1) 400f else 187f

    init {
        setBackgroundColor(BG)
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }
    fun setTap(action: Runnable) { tap = action }
    fun index() = focus.index
    fun revision() = rev
    fun current(): Library.Entry? = cards.getOrNull(index())?.entry
    fun portrait(): Bitmap? = cards.getOrNull(index())?.avatar?.takeIf { it.isNotBlank() }?.let { art.get(it,true) }
    fun isVideo() = cards.getOrNull(index())?.video == true
    fun canOpenSite() = cards.isEmpty() && (slow || state == "login" || state == "empty")
    fun more() = (direct && (state == "continue" || (state == "retry" && cards.isEmpty()))) ||
        (focus.more && state != "more")
    fun nearEnd() = !liveFocus && autoPage && state == "ready" && !away && !artPaused && focus.nearEnd()
    fun cancelPageWait() = focus.cancelWait()
    fun pending() = state == "loading" || state == "more"
    fun away(value: Boolean) {
        away = value
        if (value) focus.cancelWait()
        importantForAccessibility = if (value) IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else IMPORTANT_FOR_ACCESSIBILITY_YES
        invalidate()
    }
    fun suspendArt() {
        labels.clear()
        artPaused = true
        focus.cancelWait()
        art.pause()
        removeCallbacks(updateTime)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }
    fun resumeArt() {
        artPaused = false
        if (!away) importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        art.resume()
        removeCallbacks(updateTime)
        updateTime.run()
    }
    fun close() {
        artPaused = true
        covers.evictAll()
        avatars.evictAll()
        removeCallbacks(delayed)
        removeCallbacks(updateTime)
        art.close()
    }

    fun capture(): Snapshot? {
        if (cards.isEmpty()) return null
        return Snapshot(section, cards.map { it.entry }, BooleanArray(cards.size) { cards[it].video },
            focus.capture(), scroll, state == "end", direct)
    }

    /** Called after begin. The next packet belongs to a fresh revision sequence. */
    fun restore(s: Snapshot) {
        if (s.section != section || s.entries.isEmpty()) return
        removeCallbacks(delayed)
        rev = 0
        slow = false
        touched = -1
        state = if (s.ended) "end" else "ready"
        direct = s.direct
        cards = s.entries.mapIndexed { i, entry ->
            Card(entry, s.videos[i], covers.get(entry.path).orEmpty(),
                avatars.get(entry.path.substringBefore("/posts/")).orEmpty())
        }
        focus.restore(s.anchor, cards.map { it.entry.path }, hasFooter)
        scroll = s.scroll
        repaint()
    }

    fun begin(id: Int, requested: Int) {
        section = id
        live = false
        liveFocus = false
        direct = false
        cards = emptyList()
        focus.reset(id, requested)
        scroll = 0f
        rev = 0
        slow = false
        away(false)
        state = "loading"
        touched = -1
        visibility = VISIBLE
        removeCallbacks(delayed)
        postDelayed(delayed,8500)
        resumeArt()
        repaint()
    }
    fun error() {
        removeCallbacks(delayed)
        state = "error"
        slow = false
        cards = emptyList()
        focus.reset(section,0)
        repaint()
    }
    fun login() {
        covers.evictAll()
        avatars.evictAll()
        error()
        state = "login"
        repaint()
    }

    /** FeedParser already checked artwork addresses. Never retain FeedItem or its playback choices. */
    fun present(items: List<FeedItem>, status: String) {
        if (status !in states && status != "continue" && status != "retry") return
        updateCards(status, 0, true) { fresh ->
            for (i in 0 until min(MAX_ROWS, items.size)) {
                val item = items[i]
                addCard(fresh, item.entry, item.video, item.cover, item.avatar)
            }
        }
    }

    /** Web fallback packets carry the same display metadata with their own revision sequence. */
    fun accept(raw: String?): Boolean {
        if (raw == null || raw == "null" || raw.length > 300000 || !raw.startsWith("[")) return false
        try {
            val packet = JSONArray(raw)
            val revision = packet.getInt(0)
            if (revision <= rev) return false
            val status = packet.getString(1)
            if (status !in states) return false
            val rows = packet.getJSONArray(2)
            updateCards(status, revision, false) { fresh ->
                for (i in 0 until min(MAX_ROWS, rows.length())) {
                    val row = rows.optJSONArray(i) ?: continue
                    val entry = Library.Entry(row.optString(0),row.optString(1),row.optString(2),0,0)
                    // Slot 3 stays reserved for wire compatibility.
                    addCard(fresh, entry, row.optBoolean(4),
                        ArtworkPolicy.address(row.optString(5)).orEmpty(),
                        ArtworkPolicy.address(row.optString(6)).orEmpty())
                }
            }
            return true
        } catch (_: JSONException) { return false }
    }

    private fun addCard(fresh: MutableMap<String, Card>, entry: Library.Entry,
                        video: Boolean, cover: String, avatar: String) {
        if (entry.path.isEmpty() || person == entry.path.contains("/posts/")) return
        // A duplicate without playback permission wins over an older playable card.
        val duplicate = fresh[entry.path]
        if (duplicate != null && (!duplicate.video || video)) return
        val authorPath = entry.path.substringBefore("/posts/")
        if (avatar.isNotEmpty()) avatars.put(authorPath, avatar)
        if (cover.isNotEmpty()) covers.put(entry.path, cover)
        else if (state != "loading" && state != "more") covers.remove(entry.path)
        val icon = avatars.get(authorPath).orEmpty()
        val previous = cards.getOrNull(fresh.size)
        fresh[entry.path] = if (previous != null && previous.entry.path == entry.path &&
            previous.entry.title == entry.title && previous.entry.author == entry.author &&
            previous.video == video && previous.cover == cover && previous.avatar == icon) {
            previous // Keep measured text layouts when a new page only appends rows.
        } else Card(entry, video, cover, icon)
    }

    private inline fun updateCards(status: String, revision: Int, fromApi: Boolean,
                                   fill: (MutableMap<String, Card>) -> Unit) {
        val fresh = LinkedHashMap<String, Card>()
        direct = fromApi
        rev = revision
        state = status
        if (status == "login") {
            covers.evictAll()
            avatars.evictAll()
        } else if (status != "empty") fill(fresh)
        val order = focus.refreshOrder(fresh.keys.toList(), status, MAX_ROWS)
        val previous = if (order.any { it !in fresh }) cards.associateBy { it.entry.path } else emptyMap()
        cards = order.mapNotNull { fresh[it] ?: previous[it] }
        if (cards.isEmpty() && state == "ready") state = "empty"
        if (state != "loading") { slow = false; removeCallbacks(delayed) }
        val retrying = direct && state == "more" && focus.more
        focus.submit(order, hasFooter)
        if (retrying) focus.move(android.view.KeyEvent.KEYCODE_DPAD_DOWN, true)
        if (direct && !autoPage) focus.cancelWait()
        repaint()
    }
    fun move(key: Int): Boolean {
        if (liveFocus) {
            when (key) {
                android.view.KeyEvent.KEYCODE_DPAD_LEFT -> return false
                android.view.KeyEvent.KEYCODE_DPAD_DOWN -> { liveFocus = false; repaint() }
            }
            return true
        }
        if (live && key == android.view.KeyEvent.KEYCODE_DPAD_UP && focus.row <= 0) {
            liveFocus = true
            focus.cancelWait()
            repaint()
            return true
        }
        val old = focus.index
        if (!focus.move(key, autoPage)) return false
        if (old != focus.index) repaint()
        return true
    }
    private fun repaint() {
        val rowY = gridY + focus.row * step
        val lastBottom = if (hasFooter) footerY + 53 else footerY
        val maxScroll = max(0f,lastBottom - 516f)
        scroll = when {
            index() == 0 || (!hero && focus.row == 0) -> 0f
            focus.more -> maxScroll
            rowY - scroll < 65f -> rowY - 76f
            rowY + step - scroll > 540f -> rowY + step - 532f
            else -> scroll
        }.coerceIn(0f,maxScroll)
        contentDescription = when {
            onLive() -> "Смотреть эфир"
            cards.isEmpty() -> if (state == "loading") "Загружаем публикации…" else emptyAction()
            focus.more -> footerText()
            person -> "Автор"
            isVideo() -> "Смотреть"
            else -> "Открыть запись"
        }
        invalidate()
    }
    private fun footerText() = when (state) {
        "retry" -> "Повторить загрузку"
        "more" -> "Загружаем…"
        else -> "Загрузить ещё"
    }
    private fun emptyAction() = when(state) {
        "continue" -> "Искать дальше"
        "retry" -> "Повторить"
        "login" -> "Войти на сайте"
        "error" -> "Повторить"
        "end" -> "Нет доступных публикаций"
        else -> "Открыть на сайте"
    }
    override fun onSizeChanged(w: Int,h: Int,oldW: Int,oldH: Int) {
        val rail = 67f * resources.displayMetrics.density
        scale = min((w-rail)/893f,h/540f).coerceAtLeast(.1f)
        left = rail + (w-rail-893*scale)/2 - 67*scale
        top = (h-540*scale)/2
    }
    private fun box(c: Canvas,x: Float,y: Float,w: Float,h: Float,r: Float,color: Int) {
        p.color = color
        c.drawRoundRect(x,y,x+w,y+h,r,r,p)
    }
    private fun ring(c: Canvas,x: Float,y: Float,w: Float,h: Float,r: Float) {
        if (away) return
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        box(c,x-3f,y-3f,w+6f,h+6f,r+3f,WHITE)
        p.style = Paint.Style.FILL
    }
    private fun label(c: Canvas,text: String,x: Float,y: Float,size: Float,color: Int=WHITE,
                      width: Float=900f,bold: Boolean=false,center: Boolean=false) {
        font.textSize = size
        font.typeface = if (bold) Typeface.DEFAULT_BOLD else medium
        font.color = color
        font.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
        val s = labels.fit(text,size,width,bold) {
            TextUtils.ellipsize(text,font,width.coerceAtLeast(1f),TextUtils.TruncateAt.END).toString()
        }
        c.drawText(s,x,y,font)
    }
    private fun headline(text: String,size: Float,w: Int,lines: Int): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = size
        paint.color = WHITE
        return StaticLayout.Builder.obtain(text,0,text.length,paint,w).setIncludePad(false)
            .setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).build()
    }
    private fun clip(c: Canvas,x: Float,y: Float,w: Float,h: Float,r: Float) {
        mask.rewind()
        mask.addRoundRect(x,y,x+w,y+h,r,r,Path.Direction.CW)
        c.save()
        c.clipPath(mask)
    }
    private fun bitmap(c: Canvas,b: Bitmap,x: Float,y: Float,w: Float,h: Float,
                       shader: BitmapShader? = null, radius: Float = 0f) {
        val s = min(b.width/w,b.height/h)
        val dx = ((b.width-w*s)/2).roundToInt()
        val dy = ((b.height-h*s)/2).roundToInt()
        source.set(dx,dy,b.width-dx,b.height-dy)
        dest.set(x,y,x+w,y+h)
        p.color = Color.WHITE
        if (shader == null || source.isEmpty) {
            c.drawBitmap(b,source,dest,p)
            return
        }
        // Reuse the same center crop, sampling the texture directly inside
        // the rounded geometry instead of constructing a clip path per tile.
        textureSource.set(source)
        textureMatrix.setRectToRect(textureSource,dest,Matrix.ScaleToFit.FILL)
        shader.setLocalMatrix(textureMatrix)
        p.shader = shader
        c.drawRoundRect(dest,radius,radius,p)
        p.shader = null
    }
    private fun avatar(c: Canvas,item: Card,cx: Float,cy: Float,r: Float) {
        val b = if (item.avatar.isEmpty()) null else art.picture(item.avatar,true)
        if (b == null) {
            p.color = item.tone
            c.drawCircle(cx,cy,r,p)
            label(c,item.initials.ifEmpty {"B"},cx,cy+r*.24f,r*.69f,WHITE,1.8f*r,true,true)
        } else {
            bitmap(c,b.bitmap,cx-r,cy-r,r*2,r*2,b.shader,r)
        }
    }
    private fun cover(c: Canvas,item: Card,x: Float,y: Float,w: Float,h: Float,radius: Float=0f) {
        val b = if (item.cover.isEmpty()) null else art.picture(item.cover,false)
        if (b != null) bitmap(c,b.bitmap,x,y,w,h,if(radius>0f) b.shader else null,radius)
        else {
            box(c,x,y,w,h,radius,item.tone)
            box(c,x,y,w,h,radius,0x660d1015)
            avatar(c,item,x+w*.55f,y+h/2,min(61f,h*.27f))
        }
    }
    private fun play(c: Canvas,x: Float,y: Float,color: Int) {
        c.save(); c.translate(x,y)
        p.color = color
        c.drawPath(triangle,p)
        c.restore()
    }
    private fun featured(c: Canvas,item: Card) {
        val h = heroHeight
        val focused = index() == 0 && !away
        clip(c,L,67f,838f-shift,h,16f)
        box(c,L,67f,838f,h,0f,PANEL)
        cover(c,item,398f-shift,67f,534f,h)
        p.shader = heroShade
        p.color = Color.WHITE
        c.drawRect(L,67f,932f,67f+h,p)
        p.shader = null
        val title = item.featured ?: headline(item.entry.title,if (h>200) 27f else 23f,392,if(h>200) 5 else 3)
            .also { item.featured = it }
        val y = 67f + (h - title.height - 83f)/2
        avatar(c,item,131f,y+13,13f)
        label(c,item.entry.author,153f,y+18,15f,WHITE,357f)
        c.save(); c.translate(118f,y+35); title.draw(c); c.restore()
        val by = y+title.height+47
        val bg = if (focused) WHITE else 0xff363a40.toInt()
        val fg = if (focused) BG else WHITE
        box(c,118f,by,if(item.video) 132f else 170f,36f,18f,bg)
        if(item.video) play(c,139f,by+18,fg)
        label(c,if(item.video) "Смотреть" else "Открыть запись",if(item.video) 154f else 139f,by+23.5f,15f,fg,155f,true)
        c.restore()
        if(focused) ring(c,L,67f,838f-shift,h,16f)
    }
    private fun tile(c: Canvas,item: Card,x: Float,y: Float,focused: Boolean) {
        val w = cardWidth
        if(person) {
            box(c,x,y,w,190f,15f,if(focused) 0xff292c31.toInt() else PANEL)
            avatar(c,item,x+w/2,y+71,52f)
            label(c,item.entry.title,x+w/2,y+150,17f,WHITE,w-16,true,true)
            label(c,"Публикации автора",x+w/2,y+172,13f,if(focused) PEACH else MUTED,w-10,false,true)
            if (focused) ring(c,x,y,w,190f,15f)
            return
        }
        cover(c,item,x,y,w,142f,12f)
        val badge = if(focused) WHITE else 0xe50a0b0d.toInt()
        val ink = if(focused) BG else WHITE
        if(item.video) {
            box(c,x+w-40,y+107,31f,26f,8f,badge)
            play(c,x+w-24.5f,y+120,ink)
        } else {
            box(c,x+w-77,y+107,68f,26f,8f,badge)
            label(c,"Запись",x+w-43,y+124,13f,ink,65f,false,true)
        }
        if(focused) ring(c,x,y,w,142f,12f)
        val title = item.line ?: headline(item.entry.title,16f,268,2).also { item.line = it }
        c.save(); c.translate(x,y+151); title.draw(c); c.restore()
        avatar(c,item,x+10,y+198,10f)
        label(c,item.entry.author,x+26,y+202.5f,13f,MUTED,w-26f)
    }
    private fun header(c: Canvas) {
        clip(c,L,15f,30f,30f,8f)
        bitmap(c,brand,L,15f,30f,30f)
        c.restore()
        label(c,"Boosty",134f,38f,22f,WHITE,110f,true)
        box(c,222f,21f,1f,19f,0f,0xff484b51.toInt())
        val name = when(section) {
            SUBS -> "Подписки"
            VIDEO -> "Видео"
            AUTHOR -> cards.firstOrNull()?.entry?.author ?: "Автор"
            POST -> "Запись"
            else -> "Главная"
        }
        label(c,name,238f,36f,17f,WHITE,min(530f,(if(live) 465f else 612f)-shift))
        if (live) {
            val marked = liveFocus && !away
            val x = 723f-shift
            box(c,x,13f,118f,34f,17f,if(marked) WHITE else 0xffc72b3d.toInt())
            p.color = if (marked) 0xffc72b3d.toInt() else WHITE
            c.drawCircle(x+19f,30f,4f,p)
            label(c,"В эфире",x+32f,35.5f,15f,if(marked) BG else WHITE,79f,true)
        }
        label(c,time,907f-shift,36f,17f,WHITE,60f,false,true)
    }
    private fun skeleton(c: Canvas) {
        if(section==HOME || section==POST) {
            box(c,L,67f,838f,187f,16f,PANEL)
            box(c,118f,99f,130f,13f,7f,SHIMMER)
            box(c,118f,135f,315f,22f,8f,SHIMMER)
            box(c,118f,190f,132f,35f,18f,SHIMMER)
        }
        val start = if(section==HOME||section==POST) 298f else 100f
        for(i in 0 until focus.columns) {
            val x = L + i * stride
            box(c,x,start,cardWidth,142f,12f,PANEL)
            box(c,x,start+155,cardWidth*.81f,14f,6f,SHIMMER)
            box(c,x,start+183,cardWidth*.48f,11f,5f,SHIMMER)
        }
        label(c,if(person) "Загружаем подписки…" else "Загружаем публикации…",L,start-17,16f,MUTED)
    }
    private fun empty(c: Canvas) {
        if(state=="loading" && !slow) { skeleton(c);return }
        box(c,L,67f,838f-shift,433f,17f,PANEL)
        val (heading,explanation) = when(state) {
            "login" -> "Войдите в Boosty" to "После входа здесь появятся публикации ваших авторов."
            "error", "retry" -> "Не удалось загрузить страницу" to "Проверьте подключение и повторите попытку."
            "loading" -> "Загрузка занимает больше времени" to "Можно подождать или открыть страницу в Boosty."
            "continue" -> "Пока нет подходящих записей" to "Нажмите ОК, чтобы посмотреть следующие публикации."
            "end" -> emptyAction() to "Выберите другой раздел в меню слева."
            else -> (if(person) "Подписок пока не видно" else if(section==VIDEO) "В этой части ленты нет видео"
                     else "Нет доступных публикаций") to "Проверьте доступ на странице Boosty."
        }
        label(c,heading,130f,245f,26f,WHITE,560f,true)
        label(c,explanation,130f,280f,16f,MUTED,535f)
        if (state != "end") {
            box(c,130f,313f,186f,42f,21f,WHITE)
            label(c,emptyAction(),223f,340f,16f,BG,175f,true,true)
        }
        if(shift>28f) return
        clip(c,715f,197f,157f,157f,38f)
        bitmap(c,brand,715f,197f,157f,157f)
        c.restore()
    }
    override fun onDraw(canvas: Canvas) {
        val c = canvas
        c.save()
        c.translate(left,top);c.scale(scale,scale)
        val dx = shift
        c.save()
        c.translate(dx,0f)
        header(c)
        if(cards.isEmpty()) empty(c)
        else {
            c.save()
            c.clipRect(67f,56f,960f,540f)
            c.translate(0f,-scroll)
            val showHero = hero && scroll < heroHeight + 20f
            var firstVisible = if (showHero) 0 else -1
            var lastVisible = firstVisible
            if (showHero) featured(c,cards.first())
            if(cards.size>first || hasFooter) {
                val name = when(section){
                    HOME -> "В ленте"
                    VIDEO -> "Видео из ленты"
                    SUBS -> "Мои авторы"
                    else -> "Публикации"
                }
                label(c,name,L,gridY-16,20f,WHITE,600f,true)
                label(c,""+cards.size,908f-dx,gridY-16,15f,MUTED,50f,false,true)
            }
            for(i in firstCatalogTile(first,focus.columns,step,gridY,scroll) until cards.size) {
                val n = i-first
                val y = gridY+n/focus.columns*step
                if(y>scroll+546f) break
                if(y+step<scroll+56f) continue
                if (firstVisible < 0) firstVisible = i
                lastVisible = i
                tile(c,cards[i],L+n%focus.columns*stride,y,i==index() && !away && !liveFocus)
            }
            if(hasFooter && footerY < scroll+540f) {
                val marked = focus.more && !away
                box(c,L,footerY,838f-dx,49f,12f,if(marked) WHITE else PANEL)
                label(c,footerText(),513f-dx/2,footerY+30,16f,if(marked) BG else WHITE,600f,true,true)
            }
            c.restore()
            // The same bounded Artwork queue receives visible requests first. Never prefetch media.
            if (!artPaused && !away && isShown) {
                for (i in focus.prefetch(firstVisible, lastVisible)) {
                    val card = cards[i]
                    if (person || card.cover.isEmpty()) art.get(card.avatar, true)
                    else art.get(card.cover)
                }
            }
        }
        c.restore()
        if (rail > 0) {
            val fadeTop = if (hero) max(56f, gridY-scroll-6f) else 56f
            p.shader = shelfShade
            p.alpha = (255f*rail).roundToInt()
            c.drawRect(848f,fadeTop,960f,540f,p)
            p.shader = null
            p.alpha = 255
            c.drawColor(RailMotion.dim(rail))
        }
        c.restore()
    }
    private fun hit(x: Float,y: Float): Int {
        val u = (x-left)/scale-L-shift
        val v = (y-top)/scale
        if (live && (x-left)/scale in 723f..841f && v in 13f..47f) return LIVE_BUTTON
        if(u !in 0f..838f || v<56) return -1
        val cy = v+scroll
        if(cards.isEmpty()) return if (state != "end" && v in 310f..358f && u in 35f..230f) 0 else -1
        if(hero && cy in 67f..(67+heroHeight)) return 0
        if(hasFooter && cy in footerY..(footerY+49f)) return cards.size
        if(cy<gridY || u%stride>cardWidth) return -1
        return (first + ((cy-gridY)/step).toInt()*focus.columns+(u/stride).toInt()).takeIf { it<cards.size } ?: -1
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if(away) return true
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> touched=hit(event.x,event.y)
            MotionEvent.ACTION_UP -> {
                if(touched>=0 && hit(event.x,event.y)==touched) {
                    liveFocus = live && touched == LIVE_BUTTON
                    if (!liveFocus) focus.select(touched)
                    repaint()
                    performClick()
                }
                touched=-1
            }
            MotionEvent.ACTION_CANCEL -> touched=-1
        }
        return true
    }
    override fun performClick(): Boolean {
        super.performClick()
        tap?.run()
        return true
    }
    private companion object {
        const val LIVE_BUTTON=121
        const val MAX_ROWS=120
        const val HOME=1
        const val SUBS=2
        const val VIDEO=3
        const val AUTHOR=8
        const val POST=9
        const val L=94f
        const val BG=0xff101113.toInt()
        const val PANEL=0xff1c1f23.toInt()
        const val WHITE=0xfff8f9fa.toInt()
        const val MUTED=0xffb7bbc1.toInt()
        const val PEACH=0xffff9a6b.toInt()
        const val SHIMMER=0xff292c31.toInt()
        val tones = intArrayOf(0xff9b4a32.toInt(),0xff594889.toInt(),0xff20605d.toInt(),
            0xff774465.toInt(),0xff36597c.toInt(),0xff756032.toInt())
        val states = setOf("loading","ready","empty","login","end","more")
    }
}
