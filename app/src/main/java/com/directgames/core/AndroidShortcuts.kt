package com.directgames.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Bundle
import org.xmlpull.v1.XmlPullParser

/**
 * What another app offers to open straight away, such as one game inside an emulator: the shortcuts written into it, and its
 * "create a shortcut" screens. From Bannerlator (GPL-3.0). Another app's words are only followed back into that app.
 */
object AndroidShortcuts {
    class Pick(val pkg: String, val name: String, /** What opens it, as a URI. */ val uri: String, val icon: Bitmap?)
    class Creator(val screen: ComponentName, val name: String)
    class App(val pkg: String, val name: String, val shortcuts: List<Pick>, val creators: List<Creator>) {
        val empty get() = shortcuts.isEmpty() && creators.isEmpty()
    }

    private const val ANDROID = "http://schemas.android.com/apk/res/android"

    /** The apps Android marks as games that offer anything of the kind. Takes a moment. */
    fun apps(context: Context): List<App> {
        val pm = context.packageManager
        val creators = pm.queryIntentActivities(Intent(Intent.ACTION_CREATE_SHORTCUT), 0).map { it.activityInfo to it.loadLabel(pm).toString().trim() }
            .groupBy({ it.first.packageName }, { Creator(ComponentName(it.first.packageName, it.first.name), it.second) })
        val screens = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.GET_META_DATA).map { it.activityInfo }.groupBy { it.packageName }
        return AndroidGames.all(context).filter { it.game }.map { a ->
            val written = screens[a.id].orEmpty().flatMap { s ->
                val at = s.metaData?.getInt("android.app.shortcuts", 0) ?: 0
                if (at == 0) emptyList() else runCatching { written(context, a.id, at) }.onFailure { android.util.Log.w("DirectGames", "shortcuts of " + a.id, it) }.getOrDefault(emptyList())
            }.distinctBy { it.uri }
            App(a.id, a.name, written, creators[a.id].orEmpty())
        }.filter { !it.empty }
    }

    private fun text(parser: android.content.res.XmlResourceParser, res: Resources, name: String): String {
        val at = parser.getAttributeResourceValue(ANDROID, name, 0)
        return (if (at != 0) runCatching { res.getString(at) }.getOrDefault("") else parser.getAttributeValue(ANDROID, name).orEmpty()).trim()
    }

    /** The shortcuts in an app's own list. Android opens the last of a shortcut's intents, so that one counts. */
    private fun written(context: Context, pkg: String, at: Int): List<Pick> {
        val res = context.packageManager.getResourcesForApplication(pkg)
        val out = mutableListOf<Pick>()
        val parser = res.getXml(at)
        try {
            var name = ""; var id = ""; var enabled = true; var picture = 0
            var intent: Intent? = null
            var extras = Bundle()
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) when (parser.name) {
                    "shortcut" -> {
                        id = parser.getAttributeValue(ANDROID, "shortcutId").orEmpty()
                        name = text(parser, res, "shortcutShortLabel").ifEmpty { text(parser, res, "shortcutLongLabel") }
                        enabled = parser.getAttributeBooleanValue(ANDROID, "enabled", true)
                        picture = parser.getAttributeResourceValue(ANDROID, "icon", 0)
                        intent = null
                    }
                    "intent" -> {
                        extras = Bundle()
                        val target = parser.getAttributeValue(ANDROID, "targetPackage")
                        intent = if (!target.isNullOrEmpty() && target != pkg) null else Intent().apply {
                            parser.getAttributeValue(ANDROID, "action")?.let { action = it }
                            val cls = parser.getAttributeValue(ANDROID, "targetClass")
                            if (cls.isNullOrEmpty()) setPackage(pkg) else component = ComponentName(pkg, if (cls.startsWith(".")) pkg + cls else cls)
                            parser.getAttributeValue(ANDROID, "data")?.let { data = Uri.parse(it) }
                        }
                    }
                    "categories", "category" -> parser.getAttributeValue(ANDROID, "name")?.let { intent?.addCategory(it) }
                    "extra" -> if (intent != null) runCatching { res.parseBundleExtra("extra", parser, extras) }
                } else if (event == XmlPullParser.END_TAG) when (parser.name) {
                    "intent" -> intent?.putExtras(extras)
                    "shortcut" -> {
                        val uri = intent?.toUri(Intent.URI_INTENT_SCHEME)
                        if (enabled && id.isNotEmpty() && uri != null && opens(context, uri, pkg)) out += Pick(pkg, name.ifEmpty { id }, uri, picture(res, picture))
                    }
                }
                event = parser.next()
            }
        } finally { parser.close() }
        return out
    }

    private fun picture(res: Resources, at: Int): Bitmap? = if (at == 0) null else runCatching {
        val d = res.getDrawable(at, null)
        Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).also { d.setBounds(0, 0, 256, 256); d.draw(Canvas(it)) }
    }.getOrNull()

    /** What a "create a shortcut" screen has answered, or null when it cannot be used. */
    @Suppress("DEPRECATION")
    fun made(context: Context, pkg: String, answer: Intent): Pick? = runCatching {
        val target = answer.getParcelableExtra<Intent>(Intent.EXTRA_SHORTCUT_INTENT) ?: return null
        if (target.component == null && target.`package` == null) target.setPackage(pkg)
        val uri = target.toUri(Intent.URI_INTENT_SCHEME)
        if (safe(uri, pkg, context.packageName) == null || !opens(context, uri, pkg)) return null
        val icon = answer.getParcelableExtra<Bitmap>(Intent.EXTRA_SHORTCUT_ICON) ?: answer.getParcelableExtra<Intent.ShortcutIconResource>(Intent.EXTRA_SHORTCUT_ICON_RESOURCE)?.let { r ->
            val res = context.packageManager.getResourcesForApplication(r.packageName)
            picture(res, res.getIdentifier(r.resourceName, null, null))
        }
        Pick(pkg, answer.getStringExtra(Intent.EXTRA_SHORTCUT_NAME)?.trim().orEmpty().ifEmpty { "Shortcut" }, uri, icon)
    }.getOrNull()

    /**
     * The kept words as something to open: only into [pkg] itself, without lending it any right to files, and never pointing at
     * this app's own files. Null: not to be opened.
     */
    fun safe(uri: String, pkg: String, own: String): Intent? {
        val intent = runCatching { Intent.parseUri(uri, Intent.URI_INTENT_SCHEME) }.getOrNull() ?: return null
        if (intent.selector != null) return null
        val target = intent.component?.packageName ?: intent.`package`
        if (target == null) intent.setPackage(pkg) else if (target != pkg) return null
        val data = intent.data
        if (data != null && data.scheme.equals("content", true) && data.authority.orEmpty().substringAfterLast('@').lowercase().let { it == own.lowercase() || it.startsWith(own.lowercase() + ".") }) return null
        intent.flags = intent.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION).inv()
        return intent
    }

    /** Whether there is a screen for it that this app may start. */
    private fun opens(context: Context, uri: String, pkg: String): Boolean {
        val intent = safe(uri, pkg, context.packageName) ?: return false
        return context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).any { r ->
            val a = r.activityInfo
            a.exported && (a.permission.isNullOrEmpty() || context.checkSelfPermission(a.permission) == PackageManager.PERMISSION_GRANTED)
        }
    }

    /** Puts it into the library as a game of its own, with the shortcut's picture or else the app's. */
    fun add(context: Context, pick: Pick): GameEntry {
        val game = Library.shortcut(pick.pkg, pick.name, pick.uri)
        Paths.covers.mkdirs()
        if (!game.icon.isFile) (pick.icon ?: AndroidGames.icon(context, pick.pkg, 256))?.let { b -> game.icon.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        return game
    }
}
