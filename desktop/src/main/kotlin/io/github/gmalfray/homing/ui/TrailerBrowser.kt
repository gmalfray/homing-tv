package io.github.gmalfray.homing.ui

import io.github.gmalfray.homing.Folders
import io.github.gmalfray.homing.HomingApp
import io.github.gmalfray.homing.Os
import io.github.gmalfray.homing.system
import java.awt.Color
import java.awt.Desktop
import java.awt.event.KeyEvent
import java.io.File
import java.io.OutputStream
import java.net.URI
import javax.swing.SwingUtilities
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.cef.CefApp
import org.cef.CefClient
import org.cef.CefSettings
import org.cef.SystemBootstrap
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.callback.CefCallback
import org.cef.callback.CefCommandLine
import org.cef.handler.CefAppHandlerAdapter
import org.cef.handler.CefDisplayHandlerAdapter
import org.cef.handler.CefFocusHandler
import org.cef.handler.CefFocusHandlerAdapter
import org.cef.handler.CefKeyboardHandler.CefKeyEvent
import org.cef.handler.CefKeyboardHandlerAdapter
import org.cef.handler.CefLifeSpanHandlerAdapter
import org.cef.handler.CefRequestHandlerAdapter
import org.cef.handler.CefResourceHandlerAdapter
import org.cef.misc.BoolRef
import org.cef.misc.IntRef
import org.cef.misc.StringRef
import org.cef.network.CefRequest
import org.cef.network.CefResponse

/**
 * Chromium livré avec Homing, pour le seul lecteur de YouTube. Démarré à la première bande-annonce : il ne coûte rien à qui
 * n'en regarde pas. À n'utiliser que depuis le fil de l'écran.
 */
internal object TrailerBrowser {
    /** Dossier du paquet. Absent sur Mac et quand Homing se lance sans son paquet. */
    private val folder: File? = System.getProperty("compose.application.resources.dir")?.let { File(it, "chromium") }
        ?.takeIf { system != Os.MAC && helper(it).canExecute() }

    /** Programme que Chromium lance à côté de Homing. S'il ne peut pas l'ouvrir, il arrête aussi Homing. */
    private fun helper(folder: File) = File(folder, if (system == Os.WINDOWS) "jcef_helper.exe" else "jcef_helper")

    private var app: CefApp? = null
    private var broken = false
    private var loaded = false

    /** Terminé quand Chromium est prêt à ouvrir une page. */
    private val ready = CompletableDeferred<Unit>()

    val available: Boolean get() = folder != null && !broken

    /**
     * Charge les fichiers de Chromium hors du fil de l'écran. Windows les fait d'abord analyser par son antivirus : la première
     * fois, cela prend des dizaines de secondes.
     */
    private suspend fun load() = withContext(Dispatchers.IO) {
        if (loaded) return@withContext
        runCatching {
            val folder = folder!!
            SystemBootstrap.setLoader { }
            runCatching { System.loadLibrary("jawt") }
            val libraries = if (system == Os.WINDOWS) listOf("chrome_elf.dll", "libcef.dll", "jcef.dll") else listOf("libjcef.so")
            libraries.forEach { System.load(File(folder, it).path) }
            // Lu en entier pour la même raison, avant que Chromium ne le lance.
            helper(folder).inputStream().use { it.copyTo(OutputStream.nullOutputStream()) }
        }.onFailure { fail(it) }
        loaded = true
    }

    /** Prépare Chromium, des dizaines de secondes la première fois. Ouverte avant, la page laisserait un écran vide pendant ce temps. */
    suspend fun prepare() {
        load()
        if (broken) return
        // Le premier client démarre Chromium.
        if (app == null) try { start(folder!!).createClient() } catch (e: Throwable) { return fail(e) }
        ready.await()
    }

    private fun fail(e: Throwable) {
        broken = true
        io.github.gmalfray.homing.data.ErrorReport.note("Bande-annonce · Chromium", e)
    }

    /**
     * Page de la bande-annonce, après [prepare] ; null si Chromium ne démarre pas. [onKey] reçoit Échap et F11, que la page garderait.
     * [onBlurry] reçoit une vidéo floue et doit répondre par [Page.replace]. [window] : fenêtre de Homing sous Windows.
     */
    fun open(videoKey: String, window: Long?, onKey: (Int) -> Unit, onBlurry: (Page, String) -> Unit): Page? = try {
        var page: Page? = null
        val keys = window?.let {
            WindowsKeys { key -> SwingUtilities.invokeLater { if (key == KeyEvent.VK_SPACE) page?.playOrPause() else onKey(key) } }
        }
        keys?.watchWindow(window)
        val client = start(folder!!).createClient()
        client.addKeyboardHandler(object : CefKeyboardHandlerAdapter() {
            override fun onPreKeyEvent(browser: CefBrowser, event: CefKeyEvent, shortcut: BoolRef): Boolean {
                if (event.windows_key_code != KeyEvent.VK_ESCAPE && event.windows_key_code != KeyEvent.VK_F11) return false
                if (event.type == CefKeyEvent.EventType.KEYEVENT_RAWKEYDOWN) SwingUtilities.invokeLater { onKey(event.windows_key_code) }
                return true
            }
        })
        // Le clavier reste à Homing : sous Linux, la page le prendrait sans jamais recevoir les touches.
        client.addFocusHandler(object : CefFocusHandlerAdapter() {
            override fun onSetFocus(browser: CefBrowser, source: CefFocusHandler.FocusSource) = true
        })
        client.addDisplayHandler(object : CefDisplayHandlerAdapter() {
            override fun onTitleChange(browser: CefBrowser, title: String) {
                if (title.startsWith("blurry:")) SwingUtilities.invokeLater { page?.let { onBlurry(it, title.removePrefix("blurry:")) } }
            }
        })
        // Un lien vers YouTube s'ouvre dans le vrai navigateur, où l'on a ses comptes et ses habitudes.
        client.addLifeSpanHandler(object : CefLifeSpanHandlerAdapter() {
            // Appelé sur le fil de Chromium, celui de ses fenêtres.
            override fun onAfterCreated(browser: CefBrowser) {
                keys?.watchCurrentThread()
                window?.let(::darkenChromium)
            }

            override fun onBeforePopup(browser: CefBrowser, frame: CefFrame, url: String, name: String): Boolean {
                outside(url)
                return true
            }
        })
        client.addRequestHandler(object : CefRequestHandlerAdapter() {
            override fun onBeforeBrowse(browser: CefBrowser, frame: CefFrame, request: CefRequest, gesture: Boolean, redirect: Boolean): Boolean {
                if (!frame.isMain || request.url.startsWith(ORIGIN)) return false
                outside(request.url)
                return true
            }
        })
        Page(client, client.createBrowser("$ORIGIN/assets/trailer.html?v=$videoKey", false, false), keys).also { page = it }
    } catch (e: Throwable) {
        // Une bibliothèque absente du système est une erreur, pas une exception : rien ici ne doit fermer Homing.
        fail(e)
        null
    }

    class Page(private val client: CefClient, private val browser: CefBrowser, private val keys: WindowsKeys?) {
        val component get() = browser.uiComponent

        init { component.background = Color.BLACK }

        fun playOrPause() = browser.executeJavaScript(PLAY_OR_PAUSE, ORIGIN, 0)

        /** Réponse à une vidéo floue : joue [key] à la place, ou garde l'actuelle. */
        fun replace(key: String?) =
            browser.executeJavaScript(if (key == null) "keepTrailer();" else "playInstead('$key');", ORIGIN, 0)

        fun close() {
            keys?.close()
            browser.close(true)
            client.dispose()
        }
    }

    /** À la fermeture de Homing, sinon Chromium continue sans lui. */
    fun stop() {
        val running = app ?: return
        SwingUtilities.invokeAndWait { running.dispose() }
        val end = System.nanoTime() + 3_000_000_000
        while (CefApp.getState() != CefApp.CefAppState.TERMINATED && System.nanoTime() < end) Thread.sleep(20)
    }

    private fun start(folder: File): CefApp = app ?: run {
        // java-cef cherche ses fichiers dans ce chemin.
        System.setProperty("java.library.path", folder.path + File.pathSeparator + System.getProperty("java.library.path"))
        val arguments = listOfNotNull(
            "--autoplay-policy=no-user-gesture-required",
            // Aucune requête en dehors de la vidéo.
            "--disable-background-networking",
            "--disable-component-update",
            "--no-first-run",
            // Rien à cacher ici : sinon Chromium demande à GNOME un trousseau de clés, et la vidéo attend la réponse.
            "--password-store=basic".takeIf { system == Os.LINUX },
            "--lang=fr",
            "--accept-lang=fr-FR,fr",
            // La fenêtre de Java passe toujours par X11, même sous Wayland.
            "--ozone-platform=x11".takeIf { system == Os.LINUX },
        ).toTypedArray()
        check(CefApp.startup(arguments)) { "Chromium ne démarre pas" }
        if (system == Os.LINUX) System.load(File(folder, "libcef.so").path)
        val cache = File(Folders.cache, "chromium").path
        CefApp.addAppHandler(object : CefAppHandlerAdapter(arguments) {
            // Pas avant : Chromium s'arrête net si on lui parle pendant son démarrage.
            override fun onContextInitialized() {
                CefApp.getInstance().registerSchemeHandlerFactory("https", HOST) { _, _, _, _ -> TrailerPage() }
                ready.complete(Unit)
            }

            override fun onBeforeCommandLineProcessing(type: String, line: CefCommandLine) {
                if (type.isEmpty()) arguments.forEach { argument ->
                    val (name, value) = argument.removePrefix("--").split('=', limit = 2).let { it[0] to it.getOrNull(1) }
                    if (value == null) line.appendSwitch(name) else line.appendSwitchWithValue(name, value)
                }
            }
        })
        val settings = CefSettings().apply {
            windowless_rendering_enabled = false
            browser_subprocess_path = helper(folder).path
            resources_dir_path = folder.path
            locales_dir_path = File(folder, "locales").path
            root_cache_path = cache
            cache_path = cache
            locale = "fr"
            log_severity = CefSettings.LogSeverity.LOGSEVERITY_DISABLE
            background_color = CefSettings().ColorType(255, 0, 0, 0)
        }
        CefApp.getInstance(arguments, settings).also { app = it }
    }

    private fun outside(url: String) {
        if (url.startsWith("https://")) runCatching { Desktop.getDesktop().browse(URI(url)) }
    }

    /** La même page que l'app Android, donnée par Homing sous la même adresse : YouTube refuse un lecteur sans vraie origine. */
    private class TrailerPage : CefResourceHandlerAdapter() {
        private var sent = 0

        override fun processRequest(request: CefRequest, callback: CefCallback): Boolean {
            callback.Continue()
            return true
        }

        override fun getResponseHeaders(response: CefResponse, length: IntRef, redirect: StringRef) {
            response.mimeType = "text/html"
            response.status = 200
            length.set(page.size)
        }

        override fun readResponse(out: ByteArray, wanted: Int, read: IntRef, callback: CefCallback): Boolean {
            val n = minOf(wanted, page.size - sent)
            read.set(n)
            if (n <= 0) return false
            page.copyInto(out, 0, sent, sent + n)
            sent += n
            return true
        }
    }

    private val page: ByteArray by lazy {
        HomingApp::class.java.getResourceAsStream("/trailer.html")!!.use { it.readBytes().decodeToString() }
            .replace("</body>", "$WAITING</body>").encodeToByteArray()
    }

    private const val HOST = "appassets.androidplatform.net"
    private const val ORIGIN = "https://$HOST"
    /**
     * Rond d'attente par-dessus le lecteur, retiré quand la vidéo commence. Si elle ne commence pas 5 secondes après le chargement,
     * YouTube a sans doute quelque chose à dire ou à demander.
     */
    private const val WAITING = """<style>
#attente { position: fixed; inset: 0; background: #000; pointer-events: none; }
#attente::after { content: ''; position: absolute; left: 50%; top: 50%; width: 36px; height: 36px; margin: -20px; border: 4px solid #f2f2f7;
  border-top-color: transparent; border-radius: 50%; animation: tour 1s linear infinite; }
@keyframes tour { to { transform: rotate(360deg); } }
</style><div id="attente"></div><script>
var waiting = document.getElementById('attente');
var watch = setInterval(function () { if (player && player.getPlayerState && player.getPlayerState() === 1) show(); }, 100);
function show() { clearInterval(watch); waiting.remove(); }
window.addEventListener('load', function () { setTimeout(show, 5000); });
</script>"""
    private const val PLAY_OR_PAUSE = "if (player && player.getPlayerState) player.getPlayerState() === 1 ? player.pauseVideo() : player.playVideo()"
}
