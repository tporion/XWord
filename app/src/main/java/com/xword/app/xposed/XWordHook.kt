package com.xword.app.xposed

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.text.BoringLayout
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.widget.TextView
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XC_MethodReplacement
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.lang.reflect.Modifier
import kotlin.math.abs

/**
 * LSPosed / Vector Xposed hook for X (com.twitter.android) and any other scoped app.
 *
 * v4 Spatial Context Extraction Engine:
 *   - Captures the exact on-screen selection bounding box via ActionMode.Callback2.onGetContentRect()
 *     (and Compose TextSelectionRange semantics when available), so when multiple tweets/replies on
 *     screen share the same English word, the exact tweet under the user's highlight wins decisively.
 *   - Layer 0 (R8-proof & Compose-proof): Framework StaticLayout / BoringLayout / TextView render ring.
 *   - Layer 1: Direct TextView selection (zero clipboard pollution).
 *   - Layer 2: Live View tree + AccessibilityNodeProvider + unconditional Compose SemanticsOwner
 *     reflection with per-node screen Rect bounds.
 *   - Layer 3: Synchronous ClipboardManager.setPrimaryClip hook for Compose selection menus.
 */
class XWordHook : IXposedHookLoadPackage {

    companion object {
        private const val TAG = "XWordHook"
        private const val SELF_PACKAGE = "com.xword.app"
        private const val POPUP_ACTIVITY = "com.xword.app.ui.LookupPopupActivity"
        private const val ACTION_LOOKUP = "com.xword.app.ACTION_LOOKUP"
        private const val HOOK_VERSION = 4

        private const val MENU_ID_XWORD = 0x58574F52 // "XWOR"
        private const val MENU_TITLE = "查词"

        private const val MAX_RENDER_BUFFER = 90
        private const val MAX_AUTHOR_BUFFER = 24

        private val HANDLE_REGEX = Regex("@[A-Za-z0-9_]{1,30}")
        private val UI_CHROME_MARKERS = listOf(
            "次浏览", "views", "转发", "转帖", "回复", "点赞", "书签",
            "Reposts", "Quotes", "Likes", "Bookmarks", "翻译自", "Translate post",
            "隐藏翻译", "Show original", "订阅", "翻译帖子"
        )
        private val EXPAND_TRUNCATION_MARKERS = listOf(
            "显示更多", "Show more", "查看更多", "Read more", "显示此对话", "Show this thread"
        )
    }

    private data class RenderedEntry(
        val text: String,
        val timestamp: Long
    )

    private data class LocatedText(
        val text: String,
        val screenRect: Rect?,
        val fromHostSubtree: Boolean,
        val isSelectionNode: Boolean = false
    )

    private data class PendingClipboardCapture(
        val context: Context,
        val sourcePkg: String,
        val locatedTexts: List<LocatedText>,
        val renderTexts: List<String>,
        val nearbyAuthors: List<String>,
        val selectionScreenRect: Rect?,
        val expiresAt: Long,
        var handled: Boolean = false
    )

    private val renderLock = Any()
    private val renderRing = ArrayDeque<RenderedEntry>(MAX_RENDER_BUFFER + 4)
    private val authorRing = ArrayDeque<String>(MAX_AUTHOR_BUFFER + 4)

    @Volatile
    private var pendingCapture: PendingClipboardCapture? = null

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName == SELF_PACKAGE) {
            hookSelfStatus(lpparam.classLoader)
            return
        }

        try {
            hookFrameworkTextRendering()
            hookStartActionMode(lpparam.packageName)
            hookClipboardSetPrimaryClip()
            XposedBridge.log("$TAG: v$HOOK_VERSION hooked ${lpparam.packageName} successfully")
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: Failed to hook ${lpparam.packageName}: ${t.message}")
            XposedBridge.log(t)
        }
    }

    private fun hookSelfStatus(classLoader: ClassLoader) {
        try {
            val clazz = XposedHelpers.findClass(
                "com.xword.app.xposed.XWordHookStatus",
                classLoader
            )
            XposedHelpers.findAndHookMethod(
                clazz,
                "isModuleActive",
                XC_MethodReplacement.returnConstant(true)
            )
            XposedHelpers.findAndHookMethod(
                clazz,
                "hookVersion",
                XC_MethodReplacement.returnConstant(HOOK_VERSION)
            )
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: hookSelfStatus error: ${t.message}")
        }
    }

    /**
     * Layer 0: Hooks Android Framework text layout entry points so EVERY tweet paragraph
     * (Compose, TextView, or custom StaticLayout Canvas) is recorded cleanly before selection.
     */
    private fun hookFrameworkTextRendering() {
        try {
            XposedHelpers.findAndHookMethod(
                StaticLayout.Builder::class.java,
                "obtain",
                CharSequence::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                TextPaint::class.java,
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val seq = param.args[0] as? CharSequence ?: return
                        val start = (param.args[1] as? Int) ?: 0
                        val end = (param.args[2] as? Int) ?: seq.length
                        recordRenderedSlice(seq, start, end)
                    }
                }
            )
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: StaticLayout.Builder.obtain hook error: ${t.message}")
        }

        try {
            XposedBridge.hookAllConstructors(
                StaticLayout::class.java,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val args = param.args
                        if (args.isNotEmpty() && args[0] is CharSequence) {
                            val seq = args[0] as CharSequence
                            if (args.size >= 3 && args[1] is Int && args[2] is Int) {
                                recordRenderedSlice(seq, args[1] as Int, args[2] as Int)
                            } else {
                                recordRenderedSlice(seq, 0, seq.length)
                            }
                        }
                    }
                }
            )
        } catch (_: Throwable) {
        }

        try {
            XposedBridge.hookAllMethods(
                BoringLayout::class.java,
                "make",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val seq = param.args.firstOrNull() as? CharSequence ?: return
                        recordRenderedSlice(seq, 0, seq.length)
                    }
                }
            )
        } catch (_: Throwable) {
        }

        try {
            XposedHelpers.findAndHookMethod(
                TextView::class.java,
                "setText",
                CharSequence::class.java,
                TextView.BufferType::class.java,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val seq = param.args[0] as? CharSequence ?: return
                        recordRenderedSlice(seq, 0, seq.length)
                    }
                }
            )
        } catch (_: Throwable) {
        }
    }

    private fun recordRenderedSlice(seq: CharSequence, start: Int, end: Int) {
        try {
            val len = seq.length
            if (len < 2) return
            val safeStart = start.coerceIn(0, len)
            val safeEnd = end.coerceIn(safeStart, len)
            val sliceLen = safeEnd - safeStart
            if (sliceLen < 2 || sliceLen > 2400) return

            if (sliceLen < 10) {
                if (seq[safeStart] == '@') {
                    val token = seq.subSequence(safeStart, safeEnd).toString()
                        .substringBefore(' ').substringBefore('·').trim()
                    if (HANDLE_REGEX.matches(token)) {
                        synchronized(renderLock) {
                            authorRing.remove(token)
                            authorRing.addFirst(token)
                            while (authorRing.size > MAX_AUTHOR_BUFFER) authorRing.removeLast()
                        }
                    }
                }
                return
            }

            var hasLatin = false
            var hasSpace = false
            for (i in safeStart until safeEnd) {
                val c = seq[i]
                if ((c in 'a'..'z') || (c in 'A'..'Z')) hasLatin = true
                if (c == ' ') hasSpace = true
                if (hasLatin && hasSpace) break
            }
            if (!hasLatin) return

            val str = seq.subSequence(safeStart, safeEnd).toString().trim()
            if (str.length < 10) return

            if (str.contains('@') && str.length <= 120) {
                HANDLE_REGEX.find(str)?.value?.let { handle ->
                    synchronized(renderLock) {
                        authorRing.remove(handle)
                        authorRing.addFirst(handle)
                        while (authorRing.size > MAX_AUTHOR_BUFFER) authorRing.removeLast()
                    }
                }
            }

            if (!hasSpace) return

            val now = System.currentTimeMillis()
            synchronized(renderLock) {
                if (renderRing.firstOrNull()?.text == str) return
                val iter = renderRing.iterator()
                while (iter.hasNext()) {
                    if (iter.next().text == str) {
                        iter.remove()
                        break
                    }
                }
                renderRing.addFirst(RenderedEntry(str, now))
                while (renderRing.size > MAX_RENDER_BUFFER) {
                    renderRing.removeLast()
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun snapshotRenderBuffer(): Pair<List<String>, List<String>> {
        synchronized(renderLock) {
            val texts = ArrayList<String>(renderRing.size)
            for (e in renderRing) {
                texts.add(e.text)
                if (e.text.contains('\n')) {
                    e.text.split('\n').forEach { line ->
                        val t = line.trim()
                        if (t.length >= 10) texts.add(t)
                    }
                }
            }
            val authors = ArrayList<String>(authorRing)
            return texts to authors
        }
    }

    private fun hookClipboardSetPrimaryClip() {
        try {
            XposedHelpers.findAndHookMethod(
                ClipboardManager::class.java,
                "setPrimaryClip",
                ClipData::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val pending = pendingCapture ?: return
                        if (pending.handled || System.currentTimeMillis() > pending.expiresAt) {
                            pendingCapture = null
                            return
                        }
                        val clip = param.args[0] as? ClipData ?: return
                        if (clip.itemCount == 0) return
                        val copied = clip.getItemAt(0)?.text?.toString()?.trim().orEmpty()
                        if (copied.isEmpty()) return

                        pending.handled = true
                        pendingCapture = null
                        dispatchResolvedLookup(
                            context = pending.context,
                            selectedWord = copied,
                            locatedTexts = pending.locatedTexts,
                            renderTexts = pending.renderTexts,
                            nearbyAuthors = pending.nearbyAuthors,
                            selectionScreenRect = pending.selectionScreenRect,
                            sourcePkg = pending.sourcePkg
                        )
                    }
                }
            )
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: hookClipboardSetPrimaryClip error: ${t.message}")
        }
    }

    private fun hookStartActionMode(packageName: String) {
        XposedHelpers.findAndHookMethod(
            View::class.java,
            "startActionMode",
            ActionMode.Callback::class.java,
            Int::class.javaPrimitiveType,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        val view = param.thisObject as? View ?: return
                        val cb = param.args[0] as? ActionMode.Callback ?: return
                        val type = param.args[1] as? Int ?: ActionMode.TYPE_PRIMARY
                        if (cb is WrappedCallbackMarker) return

                        param.args[0] = wrapCallback(view, cb, type, packageName)
                    } catch (t: Throwable) {
                        XposedBridge.log("$TAG: startActionMode(cb, type) error: ${t.message}")
                    }
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            View::class.java,
            "startActionMode",
            ActionMode.Callback::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    try {
                        val view = param.thisObject as? View ?: return
                        val cb = param.args[0] as? ActionMode.Callback ?: return
                        if (cb is WrappedCallbackMarker) return

                        param.args[0] = wrapCallback(view, cb, ActionMode.TYPE_PRIMARY, packageName)
                    } catch (t: Throwable) {
                        XposedBridge.log("$TAG: startActionMode(cb) error: ${t.message}")
                    }
                }
            }
        )
    }

    private interface WrappedCallbackMarker

    private fun wrapCallback(
        view: View,
        delegate: ActionMode.Callback,
        type: Int,
        packageName: String
    ): ActionMode.Callback {
        return if (delegate is ActionMode.Callback2) {
            XWordCallback2(view, delegate, type, packageName)
        } else {
            XWordCallback(view, delegate, type, packageName)
        }
    }

    private open inner class XWordCallback(
        protected val hostView: View,
        protected val delegate: ActionMode.Callback,
        protected val modeType: Int,
        protected val sourcePkg: String
    ) : ActionMode.Callback, WrappedCallbackMarker {

        private var lastMenu: Menu? = null
        @Volatile
        var lastSelectionScreenRect: Rect? = null

        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            val created = delegate.onCreateActionMode(mode, menu)
            if (created) {
                lastMenu = menu
                ensureLookupMenuItem(hostView, menu, modeType)
            }
            return created
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            val prepared = delegate.onPrepareActionMode(mode, menu)
            lastMenu = menu
            ensureLookupMenuItem(hostView, menu, modeType)
            return prepared
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            if (item.itemId == MENU_ID_XWORD) {
                handleLookupClick(hostView, delegate, mode, lastMenu, lastSelectionScreenRect, sourcePkg)
                return true
            }
            return delegate.onActionItemClicked(mode, item)
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            lastMenu = null
            lastSelectionScreenRect = null
            delegate.onDestroyActionMode(mode)
        }
    }

    private inner class XWordCallback2(
        private val hostView: View,
        private val delegate2: ActionMode.Callback2,
        modeType: Int,
        sourcePkg: String
    ) : ActionMode.Callback2(), WrappedCallbackMarker {

        private val inner = XWordCallback(hostView, delegate2, modeType, sourcePkg)

        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean =
            inner.onCreateActionMode(mode, menu)

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean =
            inner.onPrepareActionMode(mode, menu)

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean =
            inner.onActionItemClicked(mode, item)

        override fun onDestroyActionMode(mode: ActionMode) =
            inner.onDestroyActionMode(mode)

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
            delegate2.onGetContentRect(mode, view, outRect)
            try {
                if (!outRect.isEmpty) {
                    val loc = IntArray(2)
                    view.getLocationOnScreen(loc)
                    inner.lastSelectionScreenRect = Rect(
                        loc[0] + outRect.left,
                        loc[1] + outRect.top,
                        loc[0] + outRect.right,
                        loc[1] + outRect.bottom
                    )
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun ensureLookupMenuItem(view: View, menu: Menu, modeType: Int) {
        try {
            if (!isTextSelectionMenu(view, menu, modeType)) return
            if (menu.findItem(MENU_ID_XWORD) != null) return

            val item = menu.add(Menu.NONE, MENU_ID_XWORD, 0, MENU_TITLE)
            item.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: ensureLookupMenuItem error: ${t.message}")
        }
    }

    private fun isTextSelectionMenu(view: View, menu: Menu, modeType: Int): Boolean {
        if (view is TextView && view.hasSelection()) return true
        if (menu.findItem(android.R.id.copy) != null) return true
        if (menu.findItem(android.R.id.selectAll) != null && modeType == ActionMode.TYPE_FLOATING) return true
        for (i in 0 until menu.size()) {
            val title = menu.getItem(i).title?.toString().orEmpty()
            if (title.equals("Copy", ignoreCase = true) || title == "复制") {
                return true
            }
        }
        return false
    }

    private fun getViewScreenRect(v: View): Rect? {
        return try {
            if (v.visibility != View.VISIBLE || v.width <= 0 || v.height <= 0) return null
            val loc = IntArray(2)
            v.getLocationOnScreen(loc)
            Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
        } catch (_: Throwable) {
            null
        }
    }

    private fun handleLookupClick(
        view: View,
        delegate: ActionMode.Callback,
        mode: ActionMode,
        menu: Menu?,
        capturedSelectionRect: Rect?,
        sourcePkg: String
    ) {
        try {
            val selectionScreenRect = capturedSelectionRect ?: if (view !is ViewGroup) getViewScreenRect(view) else null

            // Snapshot BOTH located live view tree AND Framework StaticLayout/TextView render buffer
            val locatedTexts = collectLocatedScreenTexts(view)
            val screenTextStrings = locatedTexts.map { it.text }
            val (renderTexts, renderAuthors) = snapshotRenderBuffer()
            val nearbyAuthors = (collectAuthors(view, screenTextStrings) + renderAuthors).distinct()

            // Layer 1: Direct TextView selection (zero clipboard pollution)
            val tvWithSelection = findSelectedTextView(view)
            if (tvWithSelection != null) {
                val fullText = tvWithSelection.text?.toString().orEmpty()
                val selStart = tvWithSelection.selectionStart
                val selEnd = tvWithSelection.selectionEnd
                if (selStart >= 0 && selEnd >= 0 && selStart != selEnd) {
                    val start = minOf(selStart, selEnd).coerceIn(0, fullText.length)
                    val end = maxOf(selStart, selEnd).coerceIn(0, fullText.length)
                    val selected = fullText.substring(start, end).trim()
                    if (selected.isNotEmpty()) {
                        val directContext = extractCleanTweetContext(fullText, selected, start, end)
                        val (bestContext, captureSource) = if (directContext.length > selected.length + 2) {
                            directContext to "TextView"
                        } else {
                            resolveContextWithSource(locatedTexts, renderTexts, selected, selectionScreenRect)
                        }
                        val author = pickBestAuthor(nearbyAuthors, bestContext, screenTextStrings + renderTexts)
                        mode.finish()
                        launchLookupPopup(view.context, selected, bestContext, author, sourcePkg, captureSource)
                        return
                    }
                }
            }

            // Layer 2-3: Compose / Custom View path — arm clipboard hook + invoke Copy
            val copyItem = findCopyMenuItem(menu)
            if (copyItem != null) {
                val capture = PendingClipboardCapture(
                    context = view.context.applicationContext ?: view.context,
                    sourcePkg = sourcePkg,
                    locatedTexts = locatedTexts,
                    renderTexts = renderTexts,
                    nearbyAuthors = nearbyAuthors,
                    selectionScreenRect = selectionScreenRect,
                    expiresAt = System.currentTimeMillis() + 1200L
                )
                pendingCapture = capture

                val cm = view.context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val beforeClip = readClipboardText(cm)

                delegate.onActionItemClicked(mode, copyItem)

                val fallbackCheck = Runnable {
                    if (capture.handled) return@Runnable
                    val afterClip = readClipboardText(cm).trim()
                    if (afterClip.isNotEmpty() && (afterClip != beforeClip || afterClip.length <= 60)) {
                        capture.handled = true
                        pendingCapture = null
                        dispatchResolvedLookup(
                            context = view.context,
                            selectedWord = afterClip,
                            locatedTexts = locatedTexts,
                            renderTexts = renderTexts,
                            nearbyAuthors = nearbyAuthors,
                            selectionScreenRect = selectionScreenRect,
                            sourcePkg = sourcePkg
                        )
                    }
                }
                view.postDelayed(fallbackCheck, 120L)
                view.postDelayed(fallbackCheck, 320L)
            } else {
                mode.finish()
            }
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: handleLookupClick error: ${t.message}")
            try {
                mode.finish()
            } catch (_: Throwable) {
            }
        }
    }

    private fun dispatchResolvedLookup(
        context: Context,
        selectedWord: String,
        locatedTexts: List<LocatedText>,
        renderTexts: List<String>,
        nearbyAuthors: List<String>,
        selectionScreenRect: Rect?,
        sourcePkg: String
    ) {
        val (bestContext, captureSource) = resolveContextWithSource(
            locatedTexts = locatedTexts,
            renderTexts = renderTexts,
            selectedWord = selectedWord,
            selectionScreenRect = selectionScreenRect
        )
        val author = pickBestAuthor(nearbyAuthors, bestContext, locatedTexts.map { it.text } + renderTexts)
        XposedBridge.log(
            "$TAG: v$HOOK_VERSION word='$selectedWord' source=$captureSource ctxLen=${bestContext.length} " +
                "located=${locatedTexts.size} render=${renderTexts.size} selRect=$selectionScreenRect"
        )
        launchLookupPopup(context, selectedWord, bestContext, author, sourcePkg, captureSource)
    }

    private fun resolveContextWithSource(
        locatedTexts: List<LocatedText>,
        renderTexts: List<String>,
        selectedWord: String,
        selectionScreenRect: Rect?
    ): Pair<String, String> {
        val (fromView, spatialTag) = pickBestLocatedContext(locatedTexts, selectedWord, selectionScreenRect)
        if (fromView.isNotBlank()) {
            return fromView to "$spatialTag (n=${locatedTexts.size})"
        }
        val fromRender = pickBestUnlocatedContext(renderTexts, selectedWord, recencyWeighted = true)
        if (fromRender.isNotBlank()) {
            return fromRender to "StaticLayout (buf=${renderTexts.size})"
        }
        return "" to "未命中 (view=${locatedTexts.size}, buf=${renderTexts.size})"
    }

    private fun findSelectedTextView(startView: View): TextView? {
        if (startView is TextView && startView.hasSelection()) return startView
        val root = startView.rootView ?: return null
        var found: TextView? = null
        fun dfs(v: View) {
            if (found != null) return
            if (v is TextView && v.hasSelection()) {
                found = v
                return
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) {
                    dfs(v.getChildAt(i))
                }
            }
        }
        dfs(root)
        return found
    }

    private fun collectLocatedScreenTexts(hostView: View): List<LocatedText> {
        val collected = ArrayList<LocatedText>(64)
        val seenKeys = HashSet<String>(64)

        val hostIsLeafOrText = hostView is TextView || (hostView !is ViewGroup)

        fun addSnippet(raw: CharSequence?, rect: Rect?, fromHost: Boolean, isSelectionNode: Boolean = false) {
            val s = raw?.toString()?.trim().orEmpty()
            if (s.length < 2) return
            val rectKey = rect?.let { "${it.left},${it.top},${it.right},${it.bottom}" } ?: "none"
            val dedupKey = "$s|$rectKey|$isSelectionNode"
            if (seenKeys.add(dedupKey)) {
                collected.add(LocatedText(s, rect, fromHost, isSelectionNode))
            }
            if (s.contains('\n')) {
                s.split('\n').forEach { line ->
                    val trimmed = line.trim()
                    if (trimmed.length >= 10) {
                        val lineKey = "$trimmed|$rectKey|$isSelectionNode"
                        if (seenKeys.add(lineKey)) {
                            collected.add(LocatedText(trimmed, rect, fromHost, isSelectionNode))
                        }
                    }
                }
            }
        }

        // First visit hostView (marked fromHost only when hostView is a focused leaf/TextView,
        // not a full-screen ComposeView container)
        extractFromSingleView(
            v = hostView,
            addSnippet = { seq, rect, isSel -> addSnippet(seq, rect, hostIsLeafOrText, isSel) },
            includeProvider = true
        )

        val root = hostView.rootView ?: hostView
        var visitedViews = 0
        fun dfs(v: View) {
            if (visitedViews++ > 650) return
            if (v.visibility != View.VISIBLE) return
            if (v !== hostView) {
                extractFromSingleView(
                    v = v,
                    addSnippet = { seq, rect, isSel -> addSnippet(seq, rect, false, isSel) },
                    includeProvider = true
                )
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) {
                    dfs(v.getChildAt(i))
                }
            }
        }
        dfs(root)

        return collected
    }

    private fun extractFromSingleView(
        v: View,
        addSnippet: (CharSequence?, Rect?, Boolean) -> Unit,
        includeProvider: Boolean
    ) {
        try {
            val viewRect = getViewScreenRect(v)

            if (v is TextView) {
                addSnippet(v.text, viewRect, v.hasSelection())
            }
            addSnippet(v.contentDescription, viewRect, false)

            if (v !is TextView && v !is ViewGroup) {
                extractLayoutFields(v) { seq -> addSnippet(seq, viewRect, false) }
            }

            if (includeProvider) {
                val provider = try {
                    v.accessibilityNodeProvider
                } catch (_: Throwable) {
                    null
                }
                if (provider != null) {
                    traverseAccessibilityProvider(provider, addSnippet)
                }
                // Run Compose reflection unconditionally: AndroidComposeView's
                // accessibilityNodeProvider is non-null even when TalkBack is off!
                if (v.javaClass.name.contains("ComposeView", ignoreCase = true)) {
                    extractComposeSemanticsByReflection(v, addSnippet)
                }
            }

            if (v !is TextView) {
                val info = try {
                    v.createAccessibilityNodeInfo()
                } catch (_: Throwable) {
                    null
                }
                if (info != null) {
                    try {
                        val nodeRect = Rect()
                        info.getBoundsInScreen(nodeRect)
                        val r = if (!nodeRect.isEmpty) nodeRect else viewRect
                        addSnippet(info.text, r, false)
                        addSnippet(info.contentDescription, r, false)
                    } finally {
                        @Suppress("DEPRECATION")
                        try {
                            info.recycle()
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun traverseAccessibilityProvider(
        provider: AccessibilityNodeProvider,
        addSnippet: (CharSequence?, Rect?, Boolean) -> Unit
    ) {
        val visited = HashSet<Int>()
        val queue = ArrayDeque<Int>()
        queue.add(AccessibilityNodeProvider.HOST_VIEW_ID)
        var processed = 0

        while (queue.isNotEmpty() && processed < 350) {
            val virtualId = queue.removeFirst()
            if (!visited.add(virtualId)) continue
            processed++

            val node = try {
                provider.createAccessibilityNodeInfo(virtualId)
            } catch (_: Throwable) {
                null
            } ?: continue

            try {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                val validRect = if (!rect.isEmpty) rect else null
                val hasSelection = node.textSelectionStart >= 0 &&
                    node.textSelectionEnd >= 0 &&
                    node.textSelectionStart != node.textSelectionEnd
                addSnippet(node.text, validRect, hasSelection)
                addSnippet(node.contentDescription, validRect, false)

                val childCount = node.childCount
                for (i in 0 until childCount) {
                    val childVirtualId = extractChildVirtualId(node, i)
                    if (childVirtualId != null && !visited.contains(childVirtualId)) {
                        queue.add(childVirtualId)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                @Suppress("DEPRECATION")
                try {
                    node.recycle()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun extractChildVirtualId(node: AccessibilityNodeInfo, index: Int): Int? {
        return try {
            val childNodeId = XposedHelpers.callMethod(node, "getChildId", index) as? Long ?: return null
            try {
                XposedHelpers.callStaticMethod(
                    AccessibilityNodeInfo::class.java,
                    "getVirtualDescendantId",
                    childNodeId
                ) as? Int
            } catch (_: Throwable) {
                (childNodeId ushr 32).toInt()
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun extractComposeSemanticsByReflection(
        composeView: View,
        addSnippet: (CharSequence?, Rect?, Boolean) -> Unit
    ) {
        try {
            val owner = XposedHelpers.callMethod(composeView, "getSemanticsOwner") ?: return
            val rootNode = try {
                XposedHelpers.callMethod(owner, "getUnmergedRootSemanticsNode")
            } catch (_: Throwable) {
                XposedHelpers.callMethod(owner, "getRootSemanticsNode")
            } ?: return

            val composeLoc = IntArray(2)
            composeView.getLocationOnScreen(composeLoc)

            val queue = ArrayDeque<Any>()
            queue.add(rootNode)
            var visited = 0
            while (queue.isNotEmpty() && visited < 350) {
                visited++
                val node = queue.removeFirst()
                val nodeRect = extractComposeNodeScreenRect(node, composeLoc)
                val config = try {
                    XposedHelpers.callMethod(node, "getConfig")
                } catch (_: Throwable) {
                    null
                }
                if (config is Iterable<*>) {
                    var hasSelectionRange = false
                    val texts = ArrayList<String>(2)
                    for (entry in config) {
                        val mapEntry = entry as? Map.Entry<*, *> ?: continue
                        val keyName = mapEntry.key?.toString().orEmpty()
                        val value = mapEntry.value ?: continue
                        if (keyName.contains("Selection", ignoreCase = true)) {
                            val sVal = value.toString()
                            // Non-collapsed TextRange looks like TextRange(start, end) with start != end
                            hasSelectionRange = !sVal.contains("0, 0")
                        }
                        if (keyName.contains("Text", ignoreCase = true) ||
                            keyName.contains("Description", ignoreCase = true)
                        ) {
                            when (value) {
                                is List<*> -> value.forEach { item ->
                                    item?.toString()?.let { texts.add(it) }
                                }
                                else -> texts.add(value.toString())
                            }
                        }
                    }
                    texts.forEach { t -> addSnippet(t, nodeRect, hasSelectionRange) }
                }
                val children = try {
                    XposedHelpers.callMethod(node, "getChildren") as? List<*>
                } catch (_: Throwable) {
                    null
                }
                children?.forEach { child -> if (child != null) queue.add(child) }
            }
        } catch (_: Throwable) {
        }
    }

    private fun extractComposeNodeScreenRect(node: Any, composeLoc: IntArray): Rect? {
        return try {
            var offsetX = composeLoc[0]
            var offsetY = composeLoc[1]
            val composeRect = try {
                XposedHelpers.callMethod(node, "getBoundsInRoot")
            } catch (_: Throwable) {
                offsetX = 0
                offsetY = 0
                XposedHelpers.callMethod(node, "getBoundsInWindow")
            } ?: return null

            val left = (XposedHelpers.callMethod(composeRect, "getLeft") as? Float) ?: return null
            val top = (XposedHelpers.callMethod(composeRect, "getTop") as? Float) ?: return null
            val right = (XposedHelpers.callMethod(composeRect, "getRight") as? Float) ?: return null
            val bottom = (XposedHelpers.callMethod(composeRect, "getBottom") as? Float) ?: return null

            val r = Rect(
                offsetX + left.toInt(),
                offsetY + top.toInt(),
                offsetX + right.toInt(),
                offsetY + bottom.toInt()
            )
            if (r.isEmpty) null else r
        } catch (_: Throwable) {
            null
        }
    }

    private fun extractLayoutFields(v: View, addSnippet: (CharSequence?) -> Unit) {
        var cls: Class<*>? = v.javaClass
        var depth = 0
        while (cls != null && cls != View::class.java && depth < 3) {
            depth++
            for (field in cls.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                val type = field.type
                if (Layout::class.java.isAssignableFrom(type) || CharSequence::class.java.isAssignableFrom(type)) {
                    try {
                        field.isAccessible = true
                        when (val value = field.get(v)) {
                            is Layout -> addSnippet(value.text)
                            is CharSequence -> if (value.length >= 10) addSnippet(value)
                        }
                    } catch (_: Throwable) {
                    }
                }
            }
            cls = cls.superclass
        }
    }

    private fun pickBestLocatedContext(
        candidates: List<LocatedText>,
        selectedWord: String,
        selectionScreenRect: Rect?
    ): Pair<String, String> {
        val needle = selectedWord.trim()
        if (needle.isEmpty()) return "" to ""

        val wordBoundaryRegex = Regex("(?i)(?<![A-Za-z])${Regex.escape(needle)}(?![A-Za-z])")
        var bestText = ""
        var bestScore = Int.MIN_VALUE
        var bestReason = "ViewTree"

        for (cand in candidates) {
            val cleaned = cand.text
                .replace(Regex("[ \\t]+"), " ")
                .replace(Regex("\\n{3,}"), "\n\n")
                .trim()
            if (cleaned.length <= needle.length + 2) continue

            val exactWordMatch = wordBoundaryRegex.containsMatchIn(cleaned)
            val containsMatch = exactWordMatch || cleaned.contains(needle, ignoreCase = true)
            if (!containsMatch) continue

            var score = 0
            var reason = "ViewTree"

            if (exactWordMatch) score += 70
            if (cand.isSelectionNode) {
                score += 1200
                reason = "SelectionNode"
            }
            if (cand.fromHostSubtree) {
                score += 180
                if (reason == "ViewTree") reason = "HostView"
            }

            // Spatial proximity to exact selection highlight rect
            val cRect = cand.screenRect
            if (selectionScreenRect != null && !selectionScreenRect.isEmpty && cRect != null && !cRect.isEmpty) {
                val margin = 24
                val expanded = Rect(
                    cRect.left - margin,
                    cRect.top - margin,
                    cRect.right + margin,
                    cRect.bottom + margin
                )
                if (Rect.intersects(expanded, selectionScreenRect)) {
                    score += 700
                    // Prefer tighter text leaf node over huge parent container
                    val h = cRect.height()
                    score += when {
                        h <= 420 -> 140
                        h <= 850 -> 60
                        else -> -60
                    }
                    if (reason == "ViewTree") reason = "SpatialHit"
                } else {
                    val selCy = selectionScreenRect.centerY()
                    val selCx = selectionScreenRect.centerX()
                    val dy = when {
                        selCy < cRect.top -> cRect.top - selCy
                        selCy > cRect.bottom -> selCy - cRect.bottom
                        else -> 0
                    }
                    val dx = when {
                        selCx < cRect.left -> cRect.left - selCx
                        selCx > cRect.right -> selCx - cRect.right
                        else -> 0
                    }
                    score -= (dy / 2).coerceAtMost(650)
                    score -= (dx / 4).coerceAtMost(200)
                }
            }

            score += when (cleaned.length) {
                in 14..380 -> 80
                in 381..700 -> 45
                in 8..13 -> 35
                else -> -25
            }

            val chromeHits = UI_CHROME_MARKERS.count { cleaned.contains(it, ignoreCase = true) }
            score -= chromeHits * 45

            val expandHits = EXPAND_TRUNCATION_MARKERS.count { cleaned.contains(it, ignoreCase = true) }
            score -= expandHits * 55

            val wordCount = cleaned.split(Regex("\\s+")).size
            if (wordCount >= 3) score += 35

            score -= (cleaned.length / 80)

            if (score > bestScore) {
                bestScore = score
                bestText = cleaned
                bestReason = reason
            }
        }

        if (bestText.isEmpty()) return "" to ""

        val idx = bestText.indexOf(needle, ignoreCase = true)
        val extracted = if (idx >= 0) {
            extractCleanTweetContext(bestText, needle, idx, idx + needle.length)
        } else {
            stripTrailingChrome(bestText.take(360))
        }
        return extracted to bestReason
    }

    private fun pickBestUnlocatedContext(
        candidates: List<String>,
        selectedWord: String,
        recencyWeighted: Boolean = false
    ): String {
        val needle = selectedWord.trim()
        if (needle.isEmpty()) return ""

        val wordBoundaryRegex = Regex("(?i)(?<![A-Za-z])${Regex.escape(needle)}(?![A-Za-z])")
        var bestText = ""
        var bestScore = Int.MIN_VALUE

        candidates.forEachIndexed { idx, raw ->
            val cleaned = raw.replace(Regex("[ \\t]+"), " ").replace(Regex("\\n{3,}"), "\n\n").trim()
            if (cleaned.length <= needle.length + 2) return@forEachIndexed

            val exactWordMatch = wordBoundaryRegex.containsMatchIn(cleaned)
            val containsMatch = exactWordMatch || cleaned.contains(needle, ignoreCase = true)
            if (!containsMatch) return@forEachIndexed

            var score = 0
            if (exactWordMatch) score += 70
            score += when (cleaned.length) {
                in 14..380 -> 80
                in 381..700 -> 45
                in 8..13 -> 35
                else -> -25
            }
            val chromeHits = UI_CHROME_MARKERS.count { cleaned.contains(it, ignoreCase = true) }
            score -= chromeHits * 45
            val expandHits = EXPAND_TRUNCATION_MARKERS.count { cleaned.contains(it, ignoreCase = true) }
            score -= expandHits * 55

            val wordCount = cleaned.split(Regex("\\s+")).size
            if (wordCount >= 3) score += 35

            if (recencyWeighted) {
                score += (25 - idx).coerceAtLeast(0)
            }

            score -= (cleaned.length / 80)

            if (score > bestScore) {
                bestScore = score
                bestText = cleaned
            }
        }

        if (bestText.isEmpty()) return ""

        val idx = bestText.indexOf(needle, ignoreCase = true)
        return if (idx >= 0) {
            extractCleanTweetContext(bestText, needle, idx, idx + needle.length)
        } else {
            stripTrailingChrome(bestText.take(360))
        }
    }

    private fun extractCleanTweetContext(
        fullText: String,
        selectedWord: String,
        selStart: Int,
        selEnd: Int
    ): String {
        val normalized = fullText.replace(Regex("[ \\t]+"), " ").replace(Regex("\\n{3,}"), "\n\n").trim()
        val hasChrome = UI_CHROME_MARKERS.any { normalized.contains(it, ignoreCase = true) } ||
            EXPAND_TRUNCATION_MARKERS.any { normalized.contains(it, ignoreCase = true) }

        if (!hasChrome && normalized.length <= 360) {
            return com.xword.app.util.TextSanitizer.cleanSentence(normalized)
        }

        val paragraphs = normalized.split(Regex("\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        val matchingPara = paragraphs.firstOrNull { p ->
            p.contains(selectedWord, ignoreCase = true) && p.length > selectedWord.length + 2
        }
        if (matchingPara != null && matchingPara.length <= 360) {
            return stripTrailingChrome(matchingPara)
        }

        val source = matchingPara ?: fullText
        val start = if (source === fullText) selStart.coerceIn(0, source.length) else source.indexOf(selectedWord, ignoreCase = true).coerceAtLeast(0)
        val end = (start + selectedWord.length).coerceAtMost(source.length)

        var left = start
        val minLeft = (start - 180).coerceAtLeast(0)
        while (left > minLeft) {
            val ch = source[left - 1]
            if (ch == '\n' || ((ch == '.' || ch == '!' || ch == '?') && left < source.length && source[left].isWhitespace())) {
                break
            }
            left--
        }

        var right = end
        val maxRight = (end + 180).coerceAtMost(source.length)
        while (right < maxRight) {
            val ch = source[right]
            right++
            if (ch == '\n' || ch == '.' || ch == '!' || ch == '?') {
                break
            }
        }

        return stripTrailingChrome(
            source.substring(left, right)
                .replace(Regex("[ \\t]+"), " ")
                .trim()
        )
    }

    private fun stripTrailingChrome(text: String): String {
        var result = text.trim()
        for (marker in EXPAND_TRUNCATION_MARKERS) {
            val idx = result.indexOf(marker, ignoreCase = true)
            if (idx > 8) {
                result = result.substring(0, idx).trimEnd(' ', '·', '.', ',', '，', '…', '|', '\n')
            }
        }
        for (marker in UI_CHROME_MARKERS) {
            val idx = result.indexOf(marker, ignoreCase = true)
            if (idx > 25) {
                result = result.substring(0, idx).trimEnd(' ', '·', '.', ',', '，', '|', '\n')
            }
        }
        return com.xword.app.util.TextSanitizer.cleanSentence(result.trim())
    }

    private fun collectAuthors(startView: View, screenTexts: List<String>): List<String> {
        val authors = LinkedHashSet<String>()
        var current: View? = startView
        repeat(7) {
            val parent = current?.parent as? ViewGroup ?: return@repeat
            scanViewGroupForHandles(parent, 4, authors)
            current = parent
        }
        for (txt in screenTexts) {
            HANDLE_REGEX.findAll(txt).forEach { m ->
                val handle = m.value
                if (handle.length in 2..25) authors.add(handle)
            }
        }
        return authors.toList()
    }

    private fun scanViewGroupForHandles(group: ViewGroup, depth: Int, out: MutableSet<String>) {
        if (depth <= 0) return
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child is TextView) {
                val t = child.text?.toString()?.trim().orEmpty()
                if (t.startsWith("@")) {
                    val token = t.substringBefore(' ').substringBefore('·').trim()
                    if (HANDLE_REGEX.matches(token)) out.add(token)
                }
            } else if (child is ViewGroup) {
                scanViewGroupForHandles(child, depth - 1, out)
            }
        }
    }

    private fun pickBestAuthor(
        authors: List<String>,
        contextSentence: String,
        allTexts: List<String>
    ): String {
        if (authors.isEmpty()) return ""
        if (contextSentence.isNotBlank()) {
            val idx = allTexts.indexOfFirst { it.contains(contextSentence.take(30), ignoreCase = true) }
            if (idx >= 0) {
                val start = (idx - 4).coerceAtLeast(0)
                val end = (idx + 2).coerceAtMost(allTexts.lastIndex)
                for (i in idx downTo start) {
                    val m = HANDLE_REGEX.find(allTexts[i])
                    if (m != null) return m.value
                }
                for (i in idx..end) {
                    val m = HANDLE_REGEX.find(allTexts[i])
                    if (m != null) return m.value
                }
            }
        }
        return authors.first()
    }

    private fun findCopyMenuItem(menu: Menu?): MenuItem? {
        if (menu == null) return null
        menu.findItem(android.R.id.copy)?.let { return it }
        for (i in 0 until menu.size()) {
            val item = menu.getItem(i)
            val title = item.title?.toString().orEmpty()
            if (title.equals("Copy", ignoreCase = true) || title == "复制") {
                return item
            }
        }
        return null
    }

    private fun readClipboardText(cm: ClipboardManager?): String {
        val clip = cm?.primaryClip ?: return ""
        if (clip.itemCount == 0) return ""
        return clip.getItemAt(0)?.text?.toString().orEmpty()
    }

    private fun launchLookupPopup(
        context: Context,
        word: String,
        tweetContext: String,
        author: String,
        sourcePkg: String,
        captureSource: String
    ) {
        try {
            val intent = Intent(ACTION_LOOKUP).apply {
                setClassName(SELF_PACKAGE, POPUP_ACTIVITY)
                putExtra("word", word)
                putExtra("context", tweetContext)
                putExtra("author", author)
                putExtra("source_pkg", sourcePkg)
                putExtra("capture_source", captureSource)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            context.startActivity(intent)
        } catch (t: Throwable) {
            XposedBridge.log("$TAG: launchLookupPopup failed: ${t.message}")
        }
    }
}
