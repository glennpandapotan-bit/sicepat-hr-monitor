package com.sicepat.hrmonitor.ui

import android.net.Uri
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.sicepat.hrmonitor.data.HrViewModel
import com.sicepat.hrmonitor.data.SiteBridge

/** Form Penonaktifan Karyawan/Mitra/Agent (Apps Script di Portal E-Ticketing HC, Google Sites). */
const val FORM_NONAKTIF_URL =
    "https://script.google.com/macros/s/AKfycby3f6TbsomzeBpEriNaQ2r-sVxMLt6GEUfQmY5SY934Q_z0L9sdfGOZLscW1ph-C5kRhg/exec"

private data class Tab(val route: String, val label: String, val icon: ImageVector, val title: String)

private val TABS = listOf(
    Tab("dashboard", "Dashboard", Icons.Default.Dashboard, "Dashboard HR Outsource"),
    Tab("attendance", "Kehadiran", Icons.Default.EventAvailable, "Kehadiran"),
    Tab("fptk", "FPTK", Icons.Default.Description, "FPTK"),
    Tab("employees", "Karyawan", Icons.Default.Badge, "Karyawan OS"),
    Tab("input", "Input MP", Icons.Default.PersonAdd, "Input Man Power"),
    Tab("kandidat", "Kandidat", Icons.Default.PersonSearch, "Database Kandidat"),
)

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun App(vm: HrViewModel) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route.orEmpty()
    val needLogin by vm.needLogin.collectAsState()
    val tab = TABS.firstOrNull { it.route == route }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val kandidat = androidx.compose.runtime.remember { com.sicepat.hrmonitor.data.KandidatSettings(ctx.applicationContext) }
    val nonaktif = androidx.compose.runtime.remember { com.sicepat.hrmonitor.data.NonaktifSettings(ctx.applicationContext) }

    fun go(r: String) = nav.navigate(r) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    val submitted by vm.submitted.collectAsState()
    val welcome by vm.welcome.collectAsState()
    val watching by vm.watching.collectAsState()
    submitted?.let { text -> ShareTextDialog("Karyawan berhasil dikirim", text) { vm.submitted.value = null } }
    if (submitted == null) welcome.firstOrNull()?.let { m ->
        WhatsAppTextDialog("Kirim ke ${m.name}", m.phone, m.text) { vm.welcome.value = welcome.drop(1) }
    }

    Box(Modifier.fillMaxSize()) {
        // WebView tersembunyi pengambil data (harus menempel di layar agar JavaScript berjalan normal)
        // Diberi ukuran layar HP biasa (bukan 1 piksel) agar halaman website ter-layout normal,
        // lalu digeser jauh ke luar layar sehingga tidak terlihat dan tidak menerima sentuhan.
        Box(Modifier.requiredSize(400.dp, 800.dp).offset(x = (-5000).dp)) {
            AndroidView(
                factory = {
                    vm.bridge.webView.also {
                        (it.parent as? ViewGroup)?.removeView(it)
                        it.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            when {
                                needLogin -> "Login SSO SiCepat"
                                tab != null -> tab.title
                                route.startsWith("fptk/") -> "Detail FPTK"
                                route.startsWith("employee/") -> "Detail Karyawan"
                                route.startsWith("official") -> "Input karyawan"
                                route == "settings" -> "Pengaturan"
                                route.startsWith("nonaktifForm") -> "Form Penonaktifan"
                                route.startsWith("nonaktif") -> "Status Penonaktifan"
                                else -> "SiCepat HR"
                            }
                        )
                    },
                    navigationIcon = {
                        if (tab == null && !needLogin) IconButton(onClick = { nav.popBackStack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali")
                        }
                    },
                    actions = {
                        if (!needLogin && tab != null) IconButton(onClick = {
                            when (tab.route) {
                                "dashboard" -> vm.refreshAll()
                                "attendance" -> vm.refresh("attendance")
                                "employees" -> vm.refresh("employees")
                                "kandidat" -> vm.refreshKandidat()
                                else -> vm.refresh("fptk")
                            }
                        }) { Icon(Icons.Default.Refresh, "Muat ulang") }
                        if (!needLogin && tab != null) IconButton(onClick = { nav.navigate("nonaktif") }) {
                            Icon(Icons.Default.PersonRemove, "Form penonaktifan karyawan/mitra")
                        }
                        if (!needLogin && tab != null) IconButton(onClick = { nav.navigate("settings") }) {
                            Icon(Icons.Default.Settings, "Pengaturan")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Brand, titleContentColor = Color.White,
                        navigationIconContentColor = Color.White, actionIconContentColor = Color.White,
                    ),
                )
            },
            bottomBar = {
                if (!needLogin && tab != null) NavigationBar {
                    TABS.forEach { t ->
                        NavigationBarItem(
                            selected = t.route == route,
                            onClick = { go(t.route) },
                            icon = { Icon(t.icon, null) },
                            label = { Text(t.label, maxLines = 1, style = androidx.compose.material3.MaterialTheme.typography.labelSmall) },
                            alwaysShowLabel = false,
                            colors = NavigationBarItemDefaults.colors(indicatorColor = Color(0xFFFDECEF), selectedIconColor = Brand),
                        )
                    }
                }
            },
        ) { pad ->
            // imePadding: konten (termasuk halaman login) naik di atas keyboard, tidak tertutup
            Box(Modifier.padding(pad).consumeWindowInsets(pad).imePadding()) {
                if (watching != null) {
                    androidx.compose.material3.Surface(
                        color = Color(0xFFEFF6FF), modifier = Modifier.align(androidx.compose.ui.Alignment.TopCenter).padding(8.dp)
                            .then(Modifier),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp), shadowElevation = 4.dp,
                    ) {
                        Text("Menunggu NIK karyawan baru di $watching…", color = Info,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                    }
                }
                if (needLogin) {
                    LoginScreen(onLoggedIn = { vm.onLoggedIn() })
                } else {
                    NavHost(nav, startDestination = "dashboard") {
                        composable("dashboard") { DashboardScreen(vm) { go(it) } }
                        composable("attendance") { AttendanceScreen(vm) }
                        composable("fptk") { FptkListScreen(vm) { id -> nav.navigate("fptk/${Uri.encode(id)}") } }
                        composable("employees") { EmployeeListScreen(vm) { id -> nav.navigate("employee/${Uri.encode(id)}") } }
                        composable("input") {
                            InputMpScreen(
                                vm,
                                onInput = { id -> nav.navigate("official/${Uri.encode(id)}") },
                                onOpen = { id -> nav.navigate("fptk/${Uri.encode(id)}") },
                            )
                        }
                        composable("fptk/{id}") { e ->
                            FptkDetailScreen(
                                vm, e.arguments?.getString("id").orEmpty(),
                                onInput = { id -> nav.navigate("official/${Uri.encode(id)}") },
                                onEmployee = { id -> nav.navigate("employee/${Uri.encode(id)}") },
                            )
                        }
                        composable("employee/{id}") { e ->
                            EmployeeDetailScreen(
                                vm, e.arguments?.getString("id").orEmpty(),
                                onFptk = { id -> nav.navigate("fptk/${Uri.encode(id)}") },
                                onNonaktif = { nik -> nav.navigate("nonaktifForm?nik=${Uri.encode(nik)}") },
                            )
                        }
                        composable("kandidat") { KandidatScreen(vm) { nav.navigate("settings") } }
                        composable("nonaktif") {
                            NonaktifStatusScreen(
                                kandidat, nonaktif,
                                onAjukan = { nav.navigate("nonaktifForm?nik=") },
                                onOpenSettings = { nav.navigate("settings") },
                            )
                        }
                        composable(
                            "nonaktifForm?nik={nik}",
                            arguments = listOf(androidx.navigation.navArgument("nik") { defaultValue = "" }),
                        ) { e ->
                            NonaktifFormPage(
                                vm, nonaktif, e.arguments?.getString("nik").orEmpty(),
                                onSubmitted = { nik ->
                                    android.widget.Toast.makeText(ctx, "Pengajuan $nik tercatat. Pantau statusnya di Status Penonaktifan.", android.widget.Toast.LENGTH_LONG).show()
                                },
                                onClose = { nav.popBackStack() },
                            )
                        }
                        composable("settings") { SettingsScreen(kandidat, nonaktif) { nav.popBackStack(); vm.refreshKandidat() } }
                        composable("official/{fptk}") { e ->
                            val id = e.arguments?.getString("fptk").orEmpty()
                            val baseline = androidx.compose.runtime.remember(id) { vm.employeeIds(id) }
                            OfficialPage(
                                onKirim = { vm.watchNewEmployees(id, baseline) },
                                url = "${SiteBridge.BASE}/fptk/input-employees/$id",
                                note = "FPTK $id · isi form lalu simpan, kemudian tekan KIRIM di bawah daftar. Tekan ← untuk kembali.",
                                mobileForm = true,
                                kandidat = kandidat,
                                onOpenSettings = { nav.navigate("settings") },
                                onClose = {
                                    nav.popBackStack()
                                    vm.refresh("fptk")
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
