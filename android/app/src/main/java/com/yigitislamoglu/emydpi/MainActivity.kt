package com.yigitislamoglu.emydpi

import android.Manifest
import android.app.StatusBarManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.drawable.Icon
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.switchmaterial.SwitchMaterial
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var pageHome: View
    private lateinit var pageTest: View
    private lateinit var pageLog: View
    private lateinit var pageSettings: View

    private lateinit var statusDot: View
    private lateinit var txtStatusTitle: TextView
    private lateinit var txtStatusSub: TextView
    private lateinit var btnToggleVpn: MaterialButton
    private lateinit var swDiscord: SwitchMaterial
    private lateinit var swRoblox: SwitchMaterial
    private lateinit var swBrowsers: SwitchMaterial
    private lateinit var txtModeFact: TextView
    private lateinit var txtDnsFact: TextView
    private lateinit var txtLastFact: TextView

    private lateinit var btnRunTest: MaterialButton
    private lateinit var btnCopyReport: MaterialButton
    private lateinit var btnIssue: MaterialButton
    private lateinit var txtTestOutput: TextView
    private lateinit var scrollTest: ScrollView

    private lateinit var btnLogFilter: MaterialButton
    private lateinit var btnLogCopy: MaterialButton
    private lateinit var txtLogOutput: TextView
    private lateinit var scrollLog: ScrollView

    private lateinit var swAutoStart: SwitchMaterial
    private lateinit var btnBattery: MaterialButton
    private lateinit var btnUpdate: MaterialButton
    private lateinit var btnCheckUpdate: MaterialButton
    private lateinit var txtUpdateStatus: TextView
    private lateinit var txtUpdateSub: TextView
    private lateinit var progressUpdate: com.google.android.material.progressindicator.LinearProgressIndicator
    private var downloadingUpdate = false
    private var downloadedApk: java.io.File? = null
    private var pendingRelease: UpdateCheck.Release? = null
    private lateinit var txtLatestRelease: TextView
    private lateinit var txtReleaseNotes: TextView
    private lateinit var llCommits: LinearLayout
    private lateinit var txtCommitsStatus: TextView
    private var githubInfoLoaded = false

    private var logOnlyBad = false
    private var lastReport = ""
    private var testing = false

    private val vpnPermLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == RESULT_OK) {
            launchVpnService()
        } else {
            Toast.makeText(this, "VPN izni verilmedi.", Toast.LENGTH_SHORT).show()
        }
    }

    private val autoStartPermLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == RESULT_OK) {
            enableAutoStart()
        } else {
            swAutoStart.isChecked = false
            Toast.makeText(this, "Otomatik başlaması için VPN izni gerekiyor.", Toast.LENGTH_LONG).show()
        }
    }

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            Toast.makeText(this, "Bildirim izni verildi.", Toast.LENGTH_SHORT).show()
            // İzin geç geldiyse bekleyen güncellemeyi hemen kontrol et
            UpdateCheck.check(this, force = true)
        } else {
            // İzin yokken anahtar açık görünmesin; kullanıcıya nedenini söyle
            findViewById<SwitchMaterial>(R.id.swUpdateNotice)?.isChecked = false
            Toast.makeText(
                this,
                "Bildirim izni verilmedi. Güncellemelerden haber alamazsın; istersen Ayarlar > Uygulamalar > EMYDPI > Bildirimler'den açabilirsin.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val stateListener: () -> Unit = { runOnUiThread { refreshUi() } }
    private val logListener: () -> Unit = { runOnUiThread { refreshLog() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        setupInsets()

        findViewById<TextView>(R.id.txtVersion).text = "v${EmyState.VERSION}"

        pageHome = findViewById(R.id.pageHome)
        pageTest = findViewById(R.id.pageTest)
        pageLog = findViewById(R.id.pageLog)
        pageSettings = findViewById(R.id.pageSettings)

        statusDot = findViewById(R.id.statusDot)
        txtStatusTitle = findViewById(R.id.txtStatusTitle)
        txtStatusSub = findViewById(R.id.txtStatusSub)
        btnToggleVpn = findViewById(R.id.btnToggleVpn)
        swDiscord = findViewById(R.id.swDiscord)
        swRoblox = findViewById(R.id.swRoblox)
        swBrowsers = findViewById(R.id.swBrowsers)
        txtModeFact = findViewById(R.id.txtModeFact)
        txtDnsFact = findViewById(R.id.txtDnsFact)
        txtLastFact = findViewById(R.id.txtLastFact)

        btnRunTest = findViewById(R.id.btnRunTest)
        btnCopyReport = findViewById(R.id.btnCopyReport)
        btnIssue = findViewById(R.id.btnIssue)
        txtTestOutput = findViewById(R.id.txtTestOutput)
        scrollTest = findViewById(R.id.scrollTest)

        btnLogFilter = findViewById(R.id.btnLogFilter)
        btnLogCopy = findViewById(R.id.btnLogCopy)
        txtLogOutput = findViewById(R.id.txtLogOutput)
        scrollLog = findViewById(R.id.scrollLog)

        swDiscord.isChecked = EmyPrefs.isDiscordEnabled(this)
        swRoblox.isChecked = EmyPrefs.isRobloxEnabled(this)
        swBrowsers.isChecked = EmyPrefs.isBrowsersEnabled(this)

        swDiscord.setOnCheckedChangeListener { _, checked ->
            EmyPrefs.setDiscordEnabled(this, checked)
            if (EmyState.running) launchVpnService()
        }
        swRoblox.setOnCheckedChangeListener { _, checked ->
            EmyPrefs.setRobloxEnabled(this, checked)
            if (EmyState.running) launchVpnService()
        }
        swBrowsers.setOnCheckedChangeListener { _, checked ->
            EmyPrefs.setBrowsersEnabled(this, checked)
            if (EmyState.running) launchVpnService()
        }

        btnToggleVpn.setOnClickListener {
            if (EmyState.running) {
                startService(Intent(this, EmyVpnService::class.java).setAction(EmyVpnService.ACTION_STOP))
            } else {
                if (!swDiscord.isChecked && !swRoblox.isChecked && !swBrowsers.isChecked) {
                    Toast.makeText(this, "En az bir uygulama seç.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                askNotifications()
                val prep = VpnService.prepare(this)
                if (prep != null) vpnPermLauncher.launch(prep) else launchVpnService()
            }
        }

        setupModes()
        setupDns()
        setupAutoStart()
        setupUpdates()

        btnRunTest.setOnClickListener { runLineTest() }
        btnCopyReport.setOnClickListener {
            if (lastReport.isNotEmpty()) {
                copyClipboard("EMYDPI Rapor", lastReport)
                Toast.makeText(this, "Rapor kopyalandı.", Toast.LENGTH_SHORT).show()
            }
        }
        btnIssue.setOnClickListener {
            if (lastReport.isNotEmpty()) copyClipboard("EMYDPI Rapor", lastReport)
            Toast.makeText(this, "Rapor kopyalandı, GitHub açılıyor...", Toast.LENGTH_SHORT).show()
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/berkchy/EMYDPI/issues/new?template=baglanti-sorunu.yml")))
        }

        btnLogFilter.setOnClickListener {
            logOnlyBad = !logOnlyBad
            btnLogFilter.text = if (logOnlyBad) "Tümünü göster" else "Sadece sorunlar"
            refreshLog()
        }
        btnLogCopy.setOnClickListener {
            val txt = EmyLog.snapshot().joinToString("\n") { "${it.time} ${it.line}" }
            copyClipboard("EMYDPI Günlük", txt)
            Toast.makeText(this, "Günlük kopyalandı.", Toast.LENGTH_SHORT).show()
        }

        findViewById<MaterialButton>(R.id.btnGithub).setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/berkchy/EMYDPI")))
        }

        val nav = findViewById<BottomNavigationView>(R.id.bottomNav)
        nav.setOnItemSelectedListener { item ->
            pageHome.visibility = if (item.itemId == R.id.nav_home) View.VISIBLE else View.GONE
            pageTest.visibility = if (item.itemId == R.id.nav_test) View.VISIBLE else View.GONE
            pageLog.visibility = if (item.itemId == R.id.nav_log) View.VISIBLE else View.GONE
            pageSettings.visibility = if (item.itemId == R.id.nav_settings) View.VISIBLE else View.GONE
            if (item.itemId == R.id.nav_log) refreshLog()
            if (item.itemId == R.id.nav_settings) refreshGithubInfo()
            true
        }

        refreshUi()
        refreshLog()
    }

    override fun onStart() {
        super.onStart()
        EmyState.addStateListener(stateListener)
        EmyLog.addListener(logListener)
        showMissingApps()
        UpdateCheck.clearIfUpdated(this)
        UpdateCheck.check(this)
        refreshUi()
        refreshLog()
    }

    override fun onResume() {
        super.onResume()
        // Pil penceresi kapandığında yazı güncellensin.
        refreshBattery()
    }

    override fun onStop() {
        EmyState.removeStateListener(stateListener)
        EmyLog.removeListener(logListener)
        super.onStop()
    }

    // Android 15/16 kenardan kenara: durum ve gezinme çubuğu boşluklarını uygula.
    private fun setupInsets() {
        val root = findViewById<View>(R.id.mainRoot)
        val topBar = findViewById<View>(R.id.topBar)
        val nav = findViewById<View>(R.id.bottomNav)
        val topL = topBar.paddingLeft
        val topT = topBar.paddingTop
        val topR = topBar.paddingRight
        val topB = topBar.paddingBottom
        val navL = nav.paddingLeft
        val navT = nav.paddingTop
        val navR = nav.paddingRight
        val navB = nav.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            topBar.setPadding(topL, topT + bars.top, topR, topB)
            nav.setPadding(navL, navT, navR, navB + bars.bottom)
            insets
        }
    }

    private fun launchVpnService() {
        val intent = Intent(this, EmyVpnService::class.java).setAction(EmyVpnService.ACTION_START)
        ContextCompat.startForegroundService(this, intent)
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun setupAutoStart() {
        swAutoStart = findViewById(R.id.swAutoStart)
        btnBattery = findViewById(R.id.btnBattery)

        swAutoStart.isChecked = EmyPrefs.isAutoStart(this)
        swAutoStart.setOnCheckedChangeListener { _, checked ->
            if (!checked) {
                EmyPrefs.setAutoStart(this, false)
            } else if (!EmyPrefs.isAutoStart(this)) {
                // Telefon açılırken izin penceresi gösterilemez, izni şimdi al.
                val prep = VpnService.prepare(this)
                if (prep != null) autoStartPermLauncher.launch(prep) else enableAutoStart()
            }
        }

        btnBattery.setOnClickListener {
            if (AutoStart.isBatteryUnrestricted(this)) {
                Toast.makeText(this, "Pil kısıtlaması zaten kapalı.", Toast.LENGTH_SHORT).show()
            } else if (!AutoStart.openBatterySettings(this)) {
                Toast.makeText(this, "Telefon ayarlarında EMYDPI'nin pil kullanımını Kısıtlanmamış yap.", Toast.LENGTH_LONG).show()
            }
        }
        findViewById<MaterialButton>(R.id.btnAddTile).setOnClickListener { addTile() }
    }

    private fun enableAutoStart() {
        EmyPrefs.setAutoStart(this, true)
        if (AutoStart.isBatteryUnrestricted(this)) {
            Toast.makeText(this, "EMYDPI telefon açılınca başlayacak.", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Bir adım daha")
            .setMessage("Telefon pil tasarrufu için EMYDPI'yi kapatabilir. Açık kalması için pil kısıtlamasını kaldır.")
            .setPositiveButton("Kaldır") { _, _ -> AutoStart.openBatterySettings(this) }
            .setNegativeButton("Şimdi değil", null)
            .show()
    }

    private fun refreshBattery() {
        btnBattery.text = if (AutoStart.isBatteryUnrestricted(this)) "Pil kısıtlaması kapalı" else "Pil kısıtlamasını kaldır"
    }

    private fun addTile() {
        val help = "Bildirim panelini aşağı çek, düzenle (kalem) simgesine dokun ve EMYDPI'yi sürükle."
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(this, help, Toast.LENGTH_LONG).show()
            return
        }
        val sbm = getSystemService(StatusBarManager::class.java) ?: return
        sbm.requestAddTileService(
            ComponentName(this, EmyTileService::class.java), getString(R.string.app_name),
            Icon.createWithResource(this, R.drawable.ic_notif_shield), mainExecutor
        ) { result ->
            val msg = when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Düğme eklendi."
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "Düğme zaten ekli."
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> null
                else -> help
            }
            if (msg != null) Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
    }

    private fun setupUpdates() {
        btnUpdate = findViewById(R.id.btnUpdate)
        btnUpdate.setOnClickListener {
            val rel = UpdateCheck.available(this) ?: return@setOnClickListener
            pendingRelease = rel
            findViewById<BottomNavigationView>(R.id.bottomNav).selectedItemId = R.id.nav_settings
            startUpdateDownload(rel)
        }
        txtUpdateStatus = findViewById(R.id.txtUpdateStatus)
        txtUpdateSub = findViewById(R.id.txtUpdateSub)
        progressUpdate = findViewById(R.id.progressUpdate)
        btnCheckUpdate = findViewById(R.id.btnCheckUpdate)
        txtLatestRelease = findViewById(R.id.txtLatestRelease)
        txtReleaseNotes = findViewById(R.id.txtReleaseNotes)
        llCommits = findViewById(R.id.llCommits)
        txtCommitsStatus = findViewById(R.id.txtCommitsStatus)
        findViewById<MaterialButton>(R.id.btnAllCommits).setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/berkchy/EMYDPI/commits/main")))
        }

        val sw = findViewById<SwitchMaterial>(R.id.swUpdateNotice)
        sw.isChecked = EmyPrefs.isUpdateNotice(this)
        sw.setOnCheckedChangeListener { _, checked ->
            EmyPrefs.setUpdateNotice(this, checked)
            if (checked) askNotifications()
        }
        // Anahtar önceden açık kaydedilmiş olabilir ama bildirim izni hiç sorulmamış olabilir (temiz kurulum)
        if (sw.isChecked) askNotifications()

        btnCheckUpdate.setOnClickListener {
            when {
                downloadingUpdate -> Unit
                downloadedApk?.exists() == true -> installDownloaded()
                else -> UpdateCheck.available(this)?.let { pendingRelease = it; startUpdateDownload(it) }
                    ?: checkForUpdate()
            }
        }
        refreshUpdateCard()
    }

    private fun checkForUpdate() {
        val btn = btnCheckUpdate
        btn.isEnabled = false
        btn.text = "Kontrol ediliyor..."
        progressUpdate.visibility = View.VISIBLE
        progressUpdate.isIndeterminate = true
        // Arka planda zaten bir kontrol sürüyorsa sonuç gelmez; kilitli kalmasın.
        btn.postDelayed({
            if (!downloadingUpdate) {
                btn.isEnabled = true
                progressUpdate.visibility = View.GONE
                refreshUpdateCard()
            }
        }, 15_000)
        UpdateCheck.check(this, force = true) { ok ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                btn.isEnabled = true
                progressUpdate.visibility = View.GONE
                pendingRelease = UpdateCheck.available(this)
                refreshUpdateCard()
                githubInfoLoaded = false
                refreshGithubInfo()
                if (!ok) {
                    txtUpdateSub.text = "Kontrol edilemedi. İnternetini kontrol edip tekrar dene."
                    Toast.makeText(this, "Şu an kontrol edilemedi.", Toast.LENGTH_LONG).show()
                } else if (pendingRelease == null) {
                    Toast.makeText(this, "En güncel sürümü kullanıyorsun.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun startUpdateDownload(rel: UpdateCheck.Release) {
        if (downloadingUpdate) return
        downloadingUpdate = true
        pendingRelease = rel
        downloadedApk = null
        progressUpdate.visibility = View.VISIBLE
        progressUpdate.isIndeterminate = false
        progressUpdate.progress = 0
        txtUpdateStatus.text = "Yeni sürüm indiriliyor"
        txtUpdateSub.text = "v${rel.name} paketi indiriliyor..."
        btnCheckUpdate.isEnabled = false
        btnCheckUpdate.text = "İndiriliyor... %0"
        UpdateCheck.downloadApk(this, rel,
            onProgress = { p ->
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        progressUpdate.progress = p
                        btnCheckUpdate.text = "İndiriliyor... %$p"
                        txtUpdateSub.text = "v${rel.name} indiriliyor · %$p"
                    }
                }
            },
            onDone = { file ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    downloadingUpdate = false
                    downloadedApk = file
                    progressUpdate.visibility = View.GONE
                    btnCheckUpdate.isEnabled = true
                    refreshUpdateCard()
                    installDownloaded()
                }
            },
            onError = { msg ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    downloadingUpdate = false
                    progressUpdate.visibility = View.GONE
                    btnCheckUpdate.isEnabled = true
                    refreshUpdateCard()
                    txtUpdateSub.text = "İndirilemedi: $msg"
                    Toast.makeText(this, "Güncelleme indirilemedi.", Toast.LENGTH_LONG).show()
                }
            })
    }

    private fun installDownloaded() {
        val f = downloadedApk ?: return
        if (!f.exists()) {
            downloadedApk = null
            refreshUpdateCard()
            return
        }
        if (UpdateCheck.canInstall(this)) {
            runCatching { startActivity(UpdateCheck.installerIntent(this, f)) }
                .onFailure { Toast.makeText(this, "Kurulum ekranı açılamadı.", Toast.LENGTH_LONG).show() }
        } else {
            MaterialAlertDialogBuilder(this)
                .setTitle("Kuruluma izin ver")
                .setMessage("Güncellemeyi kurabilmek için EMYDPI'ya \"bilinmeyen kaynakları yükleme\" izni vermen gerekiyor. Açılan ekranda izin verip geri dön, sonra tekrar \"Şimdi güncelle\"ye dokun.")
                .setPositiveButton("İzin ekranını aç") { _, _ ->
                    runCatching { startActivity(UpdateCheck.installPermissionIntent(this)) }
                }
                .setNegativeButton("Vazgeç", null)
                .show()
        }
    }

    private fun refreshUpdateCard() {
        if (!::txtUpdateStatus.isInitialized || !::btnCheckUpdate.isInitialized) return
        if (downloadingUpdate) return
        val primary = ContextCompat.getColor(this, R.color.md_primary)
        val onPrimary = ContextCompat.getColor(this, R.color.md_on_primary)
        val rel = pendingRelease ?: UpdateCheck.available(this)
        val downloaded = downloadedApk?.exists() == true
        if (rel != null) {
            txtUpdateStatus.text = if (downloaded) "Yeni sürüm hazır: v${rel.name}" else "Yeni sürüm var: v${rel.name}"
            txtUpdateSub.text = if (downloaded) {
                "Kurmak için butona dokun. Ayarların korunur."
            } else {
                "v${EmyState.VERSION} kullanıyorsun. İndirip kurmak için dokun."
            }
            btnCheckUpdate.text = "Şimdi güncelle"
            btnCheckUpdate.icon = ContextCompat.getDrawable(this, R.drawable.ic_download)
            btnCheckUpdate.backgroundTintList = ColorStateList.valueOf(primary)
            btnCheckUpdate.setTextColor(onPrimary)
            btnCheckUpdate.setIconTint(ColorStateList.valueOf(onPrimary))
            btnCheckUpdate.setStrokeColor(ColorStateList.valueOf(primary))
        } else {
            txtUpdateStatus.text = "Güncelsiniz"
            val last = EmyPrefs.getLastUpdateCheck(this)
            txtUpdateSub.text = if (last > 0) {
                val whenStr = SimpleDateFormat("d MMM HH:mm", Locale("tr")).format(Date(last))
                "v${EmyState.VERSION} kullanıyorsun · Son kontrol: $whenStr"
            } else {
                "v${EmyState.VERSION} kullanıyorsun"
            }
            btnCheckUpdate.text = "Yeni sürüm var mı?"
            btnCheckUpdate.icon = ContextCompat.getDrawable(this, R.drawable.ic_refresh)
            btnCheckUpdate.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.md_secondary_container)
            )
            val onSec = ContextCompat.getColor(this, R.color.md_on_secondary_container)
            btnCheckUpdate.setTextColor(onSec)
            btnCheckUpdate.setIconTint(ColorStateList.valueOf(onSec))
            btnCheckUpdate.setStrokeColor(ColorStateList.valueOf(android.graphics.Color.TRANSPARENT))
        }
    }

    private fun refreshGithubInfo() {
        if (!::llCommits.isInitialized || githubInfoLoaded) return
        githubInfoLoaded = true
        txtCommitsStatus.visibility = View.VISIBLE
        txtCommitsStatus.text = "Commitler yükleniyor..."
        UpdateCheck.fetchCommits(8) { commits ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                renderCommits(commits)
            }
        }
        UpdateCheck.fetchLatestRelease { info ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                renderLatestRelease(info)
            }
        }
    }

    private fun formatGhDate(iso: String): String {
        if (iso.isBlank()) return ""
        return runCatching {
            val inp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = java.util.TimeZone.getTimeZone("UTC")
            }
            SimpleDateFormat("d MMM yyyy", Locale("tr")).format(inp.parse(iso)!!)
        }.getOrDefault(iso.take(10))
    }

    private fun renderLatestRelease(info: UpdateCheck.ReleaseInfo?) {
        if (info == null || info.tag.isBlank()) {
            txtLatestRelease.visibility = View.GONE
            txtReleaseNotes.visibility = View.GONE
            return
        }
        val ver = info.tag.removePrefix("android-")
        val dateStr = formatGhDate(info.publishedAt)
        txtLatestRelease.visibility = View.VISIBLE
        txtLatestRelease.text = buildString {
            append("Son sürüm: $ver")
            if (dateStr.isNotBlank()) append(" · $dateStr")
            if (info.apkSize > 0) append(" · %.1f MB".format(Locale.US, info.apkSize / 1_000_000.0))
        }
        val notes = info.body.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("**Full Changelog**") }
            .joinToString("\n")
            .trim()
        if (ver != EmyState.VERSION && notes.isNotBlank()) {
            txtReleaseNotes.visibility = View.VISIBLE
            txtReleaseNotes.text = notes.take(600)
        } else {
            txtReleaseNotes.visibility = View.GONE
        }
    }

    private fun renderCommits(commits: List<UpdateCheck.CommitInfo>) {
        llCommits.removeAllViews()
        if (commits.isEmpty()) {
            txtCommitsStatus.visibility = View.VISIBLE
            txtCommitsStatus.text = "Commitler yüklenemedi. İnternet bağlantını kontrol edip Ayarlar sekmesini tekrar aç."
            githubInfoLoaded = false
            return
        }
        txtCommitsStatus.visibility = View.GONE
        val density = resources.displayMetrics.density
        commits.forEachIndexed { idx, c ->
            if (idx > 0) {
                val div = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (1 * density).toInt())
                        .also { it.marginStart = (48 * density).toInt() }
                    setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.md_outline_variant))
                }
                llCommits.addView(div)
            }
            llCommits.addView(commitRow(c))
        }
    }

    private fun commitRow(c: UpdateCheck.CommitInfo): View {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(0, dp(6), 0, dp(6))
        }
        val circle = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_icon_chip)
        }
        val initial = TextView(this).apply {
            text = c.author.take(1).uppercase()
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.md_on_secondary_container))
            textSize = 14f
            typeface = ResourcesCompat.getFont(this@MainActivity, R.font.googlesans_bold)
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        circle.addView(initial)
        // Yazarın gerçek profil resmi (varsa) baş harfin üzerine gelir
        val avatarImg = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(36), dp(36))
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
            contentDescription = null
        }
        circle.addView(avatarImg)
        if (c.avatarUrl.isNotBlank()) {
            UpdateCheck.fetchAvatarCircle(c.avatarUrl) { bmp ->
                if (bmp != null) runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        avatarImg.setImageBitmap(bmp)
                        avatarImg.visibility = View.VISIBLE
                    }
                }
            }
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .also { it.marginStart = dp(12) }
        }
        val msg = TextView(this).apply {
            text = c.message
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.md_on_surface))
            textSize = 13.5f
            typeface = ResourcesCompat.getFont(this@MainActivity, R.font.googlesans_medium)
        }
        val sub = TextView(this).apply {
            text = "${c.author} · ${formatGhDate(c.date)} · ${c.sha}"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.md_on_surface_variant))
            textSize = 11.5f
            typeface = ResourcesCompat.getFont(this@MainActivity, R.font.googlesans_regular)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        col.addView(msg)
        col.addView(sub)
        row.addView(circle)
        row.addView(col)
        row.setOnClickListener {
            if (c.url.isNotBlank()) {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.url))) }
            }
        }
        return row
    }

    private fun iconForMode(key: String): Int = when {
        key == "auto" -> R.drawable.ic_autofix
        key.startsWith("split") -> R.drawable.ic_split
        key.startsWith("tlsrec") -> R.drawable.ic_cut
        key.startsWith("oob") || key.startsWith("disoob") -> R.drawable.ic_bolt
        key.startsWith("disorder") -> R.drawable.ic_shuffle
        else -> R.drawable.ic_tile
    }

    private fun setupModes() {
        // M3 açılır menü: ikonlu öğeler, en fazla 4 öğe görünür ve aşağı açılır; liste kendi içinde kayar
        val dd = findViewById<MaterialAutoCompleteTextView>(R.id.ddModes)
        val entries = DpiEngine.STRATEGY_INFO
        val labels = entries.map { (_, title, desc) -> "$title — $desc" }
        val adapter = object : ArrayAdapter<String>(this, R.layout.item_dropdown, labels) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = convertView ?: layoutInflater.inflate(R.layout.item_dropdown, parent, false)
                v.findViewById<ImageView>(R.id.itemIcon).setImageResource(iconForMode(entries[position].first))
                v.findViewById<TextView>(R.id.itemText).text = labels[position]
                return v
            }
        }
        dd.setAdapter(adapter)
        val density = resources.displayMetrics.density
        dd.dropDownHeight = (212 * density).toInt()
        dd.dropDownVerticalOffset = (4 * density).toInt()
        val curIndex = entries.indexOfFirst { it.first == EmyPrefs.getMode(this) }.coerceAtLeast(0)
        // Alan içinde yalnızca kısa başlık görünür; uzun açıklama yalnızca menü öğesinde
        dd.setText(entries[curIndex].second, false)
        dd.setOnItemClickListener { _, _, position, _ ->
            val chosen = entries[position].first
            dd.setText(entries[position].second, false)
            if (chosen != EmyPrefs.getMode(this)) {
                EmyPrefs.setMode(this, chosen)
                Toast.makeText(this, "Yöntem: $chosen", Toast.LENGTH_SHORT).show()
                if (EmyState.running) launchVpnService()
                refreshUi()
            }
        }
    }

    private fun setupDns() {
        val btn = findViewById<MaterialButton>(R.id.btnDns)
        val names = EmyPrefs.DNS_CHOICES
        fun label() { btn.text = "DNS tercihi: ${names.first { it.first == EmyPrefs.getDns(this) }.second}" }
        label()
        btn.setOnClickListener {
            val cur = names.indexOfFirst { it.first == EmyPrefs.getDns(this) }
            MaterialAlertDialogBuilder(this)
                .setTitle("DNS tercihi")
                .setSingleChoiceItems(names.map { it.second }.toTypedArray(), cur) { dlg, i ->
                    dlg.dismiss()
                    EmyPrefs.setDns(this, names[i].first)
                    label()
                    if (EmyState.running) launchVpnService()
                }
                .setNegativeButton("Vazgeç", null)
                .show()
        }
        findViewById<MaterialButton>(R.id.btnVpnSettings).setOnClickListener {
            runCatching { startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                .onFailure { Toast.makeText(this, "Telefon ayarlarında VPN bölümünü aç.", Toast.LENGTH_LONG).show() }
        }
    }

    private fun showMissingApps() {
        fun mark(titleId: Int, base: Int, pkgs: List<String>) {
            findViewById<TextView>(titleId).text =
                getString(base) + if (EmyVpnService.anyInstalled(this, pkgs)) "" else " · yüklü değil"
        }
        mark(R.id.txtDiscordName, R.string.app_discord, EmyVpnService.DISCORD_PKGS)
        mark(R.id.txtRobloxName, R.string.app_roblox, EmyVpnService.ROBLOX_PKGS)
        mark(R.id.txtBrowsersName, R.string.app_browsers, EmyVpnService.BROWSER_PKGS)
    }

    private fun refreshUi() {
        val on = EmyState.running
        // Durum noktası tonal: primary (çalışıyor) / error (hata) / outline (kapalı)
        val dotColor = when {
            on -> R.color.md_primary
            EmyState.lastError != null -> R.color.md_error
            else -> R.color.md_outline
        }
        statusDot.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, dotColor))
        val error = EmyState.lastError
        txtStatusTitle.text = if (on) "Çalışıyor" else if (error != null) "Başlatılamadı" else "Kapalı"
        txtStatusSub.text = if (on) {
            "Seçili uygulamalar açık. Bu ekrandan çıkabilirsin, EMYDPI arka planda çalışır."
        } else if (error != null) {
            error
        } else {
            "Başlat'a dokun; yalnızca seçtiğin uygulamalar yerel DPI/DNS atlatmadan geçer."
        }
        btnToggleVpn.text = if (on) "Durdur" else "Başlat"
        // Başlat: primary dolgu. Durdur: nötr tonal secondaryContainer (kırmızı tonu yok, tema uyumlu)
        val toggleBg = ContextCompat.getColor(this, if (on) R.color.md_secondary_container else R.color.md_primary)
        val toggleFg = ContextCompat.getColor(this, if (on) R.color.md_on_secondary_container else R.color.md_on_primary)
        btnToggleVpn.backgroundTintList = ColorStateList.valueOf(toggleBg)
        btnToggleVpn.setTextColor(toggleFg)
        btnToggleVpn.setIconTint(ColorStateList.valueOf(toggleFg))

        val update = UpdateCheck.available(this)
        btnUpdate.visibility = if (update != null) View.VISIBLE else View.GONE
        if (update != null) btnUpdate.text = "Yeni sürüm ${update.name} · İndir"

        val mode = EmyPrefs.getMode(this)
        val learned = EmyPrefs.getLearned(this)
        txtModeFact.text = if (mode == "auto") "Yöntem: Otomatik ($learned)" else "Yöntem: $mode (elle)"
        txtDnsFact.text = "DNS: ${EmyState.activeDnsName}"
        val last = EmyLog.snapshot().lastOrNull()
        txtLastFact.text = if (last != null) "Son kayıt: ${last.time} ${last.line}" else "Son kayıt: Henüz kayıt yok"
        refreshUpdateCard()
    }

    private fun refreshLog() {
        val all = EmyLog.snapshot()
        val shown = if (logOnlyBad) all.filter { it.isBad } else all
        txtLogOutput.text = if (shown.isEmpty()) {
            if (logOnlyBad) "[+] Kayıtlarda sorun yok." else "EMYDPI çalıştıkça bağlantılar burada görünür."
        } else {
            shown.joinToString("\n") { "${it.time} ${it.line}" }
        }
        scrollLog.post { scrollLog.fullScroll(View.FOCUS_DOWN) }
        val last = all.lastOrNull()
        txtLastFact.text = if (last != null) "Son kayıt: ${last.time} ${last.line}" else "Son kayıt: Henüz kayıt yok"
    }

    private fun runLineTest() {
        if (testing) return
        testing = true
        btnRunTest.isEnabled = false
        btnCopyReport.isEnabled = false
        btnIssue.isEnabled = false
        btnRunTest.text = "Deneniyor..."
        txtTestOutput.text = "Test başlatılıyor...\n"

        val sb = StringBuilder()
        val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        sb.append("EMYDPI ${EmyState.VERSION} (Android) bağlantı raporu\n")
        sb.append("Tarih: $dateStr\n")
        sb.append("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
        sb.append("Telefon: ${Build.MANUFACTURER} ${Build.MODEL}\n")
        sb.append("Yöntem ayarı: ${EmyPrefs.getMode(this)}\n\n")

        Thread {
            DpiEngine.diagnose(applicationContext) { line ->
                sb.append(line).append('\n')
                runOnUiThread {
                    txtTestOutput.text = sb.toString()
                    scrollTest.post { scrollTest.fullScroll(View.FOCUS_DOWN) }
                }
            }
            val badLogs = EmyLog.snapshot().filter { it.isBad }.takeLast(10)
            if (badLogs.isNotEmpty()) {
                sb.append("\n# Son sorunlar\n")
                badLogs.forEach { sb.append("${it.time} ${it.line}\n") }
            }
            lastReport = sb.toString()
            runOnUiThread {
                txtTestOutput.text = lastReport
                testing = false
                btnRunTest.isEnabled = true
                btnRunTest.text = "Yeniden dene"
                btnCopyReport.isEnabled = true
                btnIssue.isEnabled = true
                refreshUi()
            }
        }.start()
    }

    private fun copyClipboard(label: String, text: String) {
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}
