package my.com.fhsb.legals

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel

val Navy = Color(0xFF1E2A55)
val Navy2 = Color(0xFF2E3B6B)
val NavyText = Color(0xFFC9D2F0)
val NavySoft = Color(0xFFEEF0F6)
val Ink = Color(0xFF12172B)
val Paper = Color(0xFFF6F5F1)
val Muted = Color(0xFF5B6072)
val Body = Color(0xFF3A3F52)
val LineC = Color(0xFFE6E4DC)
val FieldBorder = Color(0xFFDAD8D0)
val Serif = FontFamily.Serif

fun riskBg(r: String) = when (r) { "Tinggi" -> Color(0xFFFEE4E2); "Sederhana" -> Color(0xFFFEF0C7); else -> Color(0xFFDCFAE6) }
fun riskFg(r: String) = when (r) { "Tinggi" -> Color(0xFF912018); "Sederhana" -> Color(0xFF93370D); else -> Color(0xFF085D3A) }

class MainActivity : ComponentActivity() {
    private val vm: LegalsVM by lazy { androidx.lifecycle.ViewModelProvider(this)[LegalsVM::class.java] }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Navy, onPrimary = Color.White, background = Paper, surface = Color.White,
                    onBackground = Ink, onSurface = Ink, secondaryContainer = NavySoft
                )
            ) { LegalsApp(vm) }
        }
    }
}

@Composable
fun LegalsApp(vm: LegalsVM = viewModel()) {
    val ctx = LocalContext.current
    LaunchedEffect(vm.toast) {
        vm.toast?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show(); vm.toast = null }
    }
    BackHandler(enabled = vm.detail != null || vm.tab != Tab.UTAMA) {
        if (vm.detail != null) vm.detail = null else vm.tab = Tab.UTAMA
    }
    Scaffold(
        containerColor = Paper,
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                navItem(vm, Tab.UTAMA, "UTAMA", Icons.Filled.Home)
                navItem(vm, Tab.KONTRAK, "KONTRAK", Icons.Filled.List)
                navItem(vm, Tab.CARIAN, "CARIAN", Icons.Filled.Search)
                navItem(vm, Tab.SETTING, "SETTING", Icons.Filled.Settings)
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (val d = vm.detail) {
                is Detail.Project -> ProjectScreen(vm, d.name)
                is Detail.ClauseView -> ClauseScreen(vm, d.clause)
                is Detail.SearchView -> SearchClauseScreen(vm, d.clause)
                Detail.Config -> ConfigScreen(vm)
                is Detail.BoxPicker -> BoxPickerScreen(vm, d.returnTab)
                null -> when (vm.tab) {
                    Tab.UTAMA -> HomeScreen(vm)
                    Tab.KONTRAK -> ContractScreen(vm)
                    Tab.CARIAN -> SearchScreen(vm)
                    Tab.SETTING -> SettingScreen(vm)
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.navItem(vm: LegalsVM, t: Tab, label: String, icon: ImageVector) {
    NavigationBarItem(
        selected = vm.tab == t && vm.detail == null,
        onClick = { vm.detail = null; vm.tab = t },
        icon = { Icon(icon, contentDescription = null) },
        label = { Text(label, fontSize = 11.sp, fontWeight = if (vm.tab == t) FontWeight.SemiBold else FontWeight.Normal) },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = Navy, selectedTextColor = Navy, indicatorColor = NavySoft,
            unselectedIconColor = Muted, unselectedTextColor = Muted
        )
    )
}

// ---------- Komponen ----------

@Composable
fun Page(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) { content() }
}

@Composable
fun TopBack(title: String, onBack: () -> Unit, action: (@Composable () -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, contentDescription = "Kembali") }
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, bg: Color = Color.White, border: Color = LineC, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val m = modifier.fillMaxWidth()
        .background(bg, RoundedCornerShape(14.dp))
        .border(1.dp, border, RoundedCornerShape(14.dp))
        .let { if (onClick != null) it.clickable { onClick() } else it }
        .padding(14.dp)
    Column(m, verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

@Composable
fun Label(t: String) = Text(t.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Muted, letterSpacing = 0.6.sp)

@Composable
fun Badge(r: String, prefix: String = "") {
    Text(
        prefix + r, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = riskFg(r),
        modifier = Modifier.background(riskBg(r), RoundedCornerShape(99.dp)).padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    Text(
        label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (on) Color.White else Ink,
        modifier = Modifier
            .background(if (on) Navy else Color.White, RoundedCornerShape(99.dp))
            .border(1.dp, if (on) Navy else FieldBorder, RoundedCornerShape(99.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 10.dp)
    )
}

@Composable
fun PrimaryButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Navy),
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) { Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun ReportButtons(vm: LegalsVM, forSearch: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { vm.report(share = false, forSearch = forSearch) }, shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, Navy), modifier = Modifier.weight(1f).height(48.dp)
        ) { Text("Muat turun PDF", color = Navy, fontWeight = FontWeight.SemiBold) }
        Button(
            onClick = { vm.report(share = true, forSearch = forSearch) }, shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Navy), modifier = Modifier.weight(1f).height(48.dp)
        ) {
            Icon(Icons.Filled.Share, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
            Text("Kongsi laporan", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun ErrorBox(msg: String) {
    Card(bg = Color(0xFFFFF6F5), border = Color(0xFFF5C9C4)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, null, tint = Color(0xFF912018), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (msg.length > 220) msg.take(220) + "…" else msg, fontSize = 13.sp, color = Color(0xFF912018))
        }
    }
}

@Composable
fun Busy(msg: String) {
    Card {
        Text(msg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        LinearProgressIndicator(color = Navy, trackColor = LineC, modifier = Modifier.fillMaxWidth())
        Text("Ini boleh mengambil masa 30–90 saat bergantung pada saiz kontrak.", fontSize = 12.sp, color = Muted)
    }
}

@Composable
fun Field(label: String, value: String, onChange: (String) -> Unit, placeholder: String = "", password: Boolean = false, number: Boolean = false, modifier: Modifier = Modifier.fillMaxWidth()) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Body)
        OutlinedTextField(
            value = value, onValueChange = onChange, singleLine = true,
            placeholder = { Text(placeholder, color = Muted) },
            visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else if (password) KeyboardType.Password else KeyboardType.Text),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Navy, unfocusedBorderColor = FieldBorder,
                focusedContainerColor = Color.White, unfocusedContainerColor = Color.White
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun FilePickCard(doc: DocFile?, emptyText: String, emptySub: String = "PDF, DOCX atau imbasan (JPG/PNG)", onPick: () -> Unit) {
    Card(border = if (doc == null) Color(0xFFA9B3D6) else FieldBorder, onClick = onPick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).background(NavySoft, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                Text(doc?.name?.substringAfterLast('.', "")?.uppercase()?.take(4) ?: "+", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Navy)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(doc?.name ?: emptyText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (doc != null) "%.1f MB · ketik untuk tukar".format(doc.bytes.size / 1048576.0) else emptySub,
                    fontSize = 12.sp, color = Muted
                )
            }
        }
    }
}

val pickTypes = arrayOf(
    "application/pdf",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "image/*", "text/plain"
)

// ---------- UTAMA ----------

@Composable
fun HomeScreen(vm: LegalsVM) {
    Page {
        vm.update?.let { u ->
            Card(bg = NavySoft, border = Color(0xFFA9B3D6), onClick = { vm.installUpdate() }) {
                Text("Versi baharu tersedia (build ${u.build})", fontWeight = FontWeight.SemiBold, color = Navy)
                Text(vm.updating ?: "Ketik untuk kemas kini. Data dan tetapan anda kekal.", fontSize = 12.sp, color = Body)
                if (vm.updating != null) LinearProgressIndicator(color = Navy, trackColor = LineC, modifier = Modifier.fillMaxWidth())
            }
        }
        Column {
            Text("Jabatan Undang-undang", fontSize = 13.sp, color = Muted)
            Text("FHSB Contract Search", fontFamily = Serif, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
        }
        Row(
            Modifier.fillMaxWidth().height(48.dp).background(Color.White, RoundedCornerShape(12.dp))
                .border(1.dp, FieldBorder, RoundedCornerShape(12.dp)).clickable { vm.tab = Tab.CARIAN }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Search, null, tint = Muted, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("Cari isu berbangkit atau klausa", color = Muted, fontSize = 15.sp)
        }
        Column(
            Modifier.fillMaxWidth().background(Navy, RoundedCornerShape(18.dp)).clickable { vm.tab = Tab.KONTRAK }.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("PDF · DOCX · Imbasan", fontSize = 12.sp, color = NavyText,
                modifier = Modifier.background(Navy2, RoundedCornerShape(99.dp)).padding(horizontal = 10.dp, vertical = 4.dp))
            Text("Semak kontrak baharu", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Text("Muat naik dokumen — setiap klausa disemak dan isu berisiko ditandakan.", color = NavyText, fontSize = 14.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("Projek", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(if (vm.lastSync.isBlank()) "Kemas kini automatik dari Box" else "Kemas kini automatik dari Box · terakhir ${vm.lastSync}", fontSize = 12.sp, color = Muted)
            }
            IconButton(onClick = { vm.loadCsv() }) { Icon(Icons.Filled.Refresh, contentDescription = "Muat semula", tint = Navy) }
        }
        if (vm.csvLoading) LinearProgressIndicator(color = Navy, trackColor = LineC, modifier = Modifier.fillMaxWidth())
        vm.csvMsg?.let { Text(it, fontSize = 13.sp, color = Muted) }
        vm.projects.forEach { (name, n) ->
            Card(onClick = { vm.detail = Detail.Project(name) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).background(NavySoft, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.List, null, tint = Navy, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$n kontrak", fontSize = 12.sp, color = Muted)
                    }
                    if (vm.projectHasNew(name)) NewTag()
                    Icon(Icons.Filled.KeyboardArrowRight, null, tint = Muted)
                }
            }
        }
    }
}

@Composable
fun ProjectScreen(vm: LegalsVM, name: String) {
    val list = vm.rows.filter { it.col("projek", "project").ifBlank { "(Tanpa nama projek)" } == name }
    Page {
        TopBack(name, { vm.detail = null })
        Text("${list.size} kontrak · ketik untuk semak", fontSize = 13.sp, color = Muted)
        list.forEach { r ->
            val path = vm.rowPath(r)
            Card(onClick = { vm.openRow(r) }) {
                Text(r.col("versi", "version").ifBlank { path.substringAfterLast('/') }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(listOf(r.col("tahun", "year"), r.col("asal", "original"), r.col("tarikh", "date")).filter { it.isNotBlank() }.joinToString(" · "),
                    fontSize = 12.sp, color = Muted)
                Text(path, fontSize = 12.sp, color = Body, fontFamily = FontFamily.Monospace)
                if (vm.opening == path) LinearProgressIndicator(color = Navy, trackColor = LineC, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

// ---------- KONTRAK ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContractScreen(vm: LegalsVM) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.pickContract(it) } }
    val a = vm.analysis
    Page {
        Text("Semakan kontrak", fontFamily = Serif, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        FilePickCard(vm.doc, "Pilih fail kontrak") { picker.launch(pickTypes) }
        if (a == null) {
            Label("Jenis kontrak")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Perkhidmatan", "NDA", "Sewaan", "Pembekalan", "Pembinaan", "Pekerjaan", "Lain-lain").forEach {
                    Chip(it, vm.contractType == it) { vm.contractType = it }
                }
            }
            Label("Kedudukan syarikat kita")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Pelanggan", "Pembekal", "Kontraktor", "Lain-lain").forEach { Chip(it, vm.ourSide == it) { vm.ourSide = it } }
            }
            vm.analysisError?.let { ErrorBox(it) }
            if (vm.analyzing) Busy("Sedang menganalisis setiap klausa…")
            else PrimaryButton("Mula analisis", enabled = vm.doc != null) { vm.analyze() }
        } else {
            Results(vm, a)
        }
    }
}

@Composable
fun Results(vm: LegalsVM, a: Analysis) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(a.contractTitle.ifBlank { vm.doc?.name ?: "" }, fontFamily = Serif, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        if (a.parties.isNotEmpty()) Text(a.parties.joinToString(" · "), fontSize = 13.sp, color = Muted)
    }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = { a.score / 100f }, color = riskFg(if (a.score >= 60) "Tinggi" else if (a.score >= 30) "Sederhana" else "Rendah"),
                    trackColor = LineC, strokeWidth = 8.dp, modifier = Modifier.size(72.dp)
                )
                Text("${a.score}", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Skor risiko / 100", fontSize = 13.sp, color = Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Badge("Tinggi", "${a.count("Tinggi")} "); Badge("Sederhana", "${a.count("Sederhana")} "); Badge("Rendah", "${a.count("Rendah")} ")
                }
            }
        }
        Text(a.summary, fontSize = 13.sp, color = Body, lineHeight = 19.sp)
    }
    ReportButtons(vm, forSearch = false)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Semua", "Tinggi", "Sederhana", "Rendah").forEach { Chip(it, vm.filter == it) { vm.filter = it } }
    }
    a.clauses.filter { vm.filter == "Semua" || it.risk == vm.filter }.forEach { c ->
        Card(onClick = { vm.detail = Detail.ClauseView(c) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Klausa ${c.no}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Muted, modifier = Modifier.weight(1f))
                vm.decisions[c.no]?.let {
                    Text(it, fontSize = 11.sp, color = Muted, modifier = Modifier.padding(end = 6.dp))
                }
                Badge(c.risk)
            }
            Text(c.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(c.issue, fontSize = 13.sp, color = Body, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
    OutlinedButton(
        onClick = { vm.analysis = null }, shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().height(48.dp)
    ) { Text("Semak kontrak lain", color = Navy) }
}

@Composable
fun Highlighted(full: String, part: String, bg: Color, fg: Color) {
    val idx = if (part.isBlank()) -1 else full.indexOf(part)
    val t = buildAnnotatedString {
        if (idx < 0) append(full) else {
            append(full.substring(0, idx))
            withStyle(SpanStyle(background = bg, color = fg)) { append(part) }
            append(full.substring(idx + part.length))
        }
    }
    Text(t, fontFamily = Serif, fontSize = 14.sp, lineHeight = 22.sp)
}

@Composable
fun ClauseScreen(vm: LegalsVM, c: Clause) {
    Page {
        TopBack("Klausa ${c.no}", { vm.detail = null })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Maklumat Carian", fontFamily = Serif, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Badge(c.risk, "Risiko ")
        }
        Text(c.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Body)
        Label("Teks asal")
        Card { Highlighted(c.original, c.riskyPart, Color(0xFFFEE4E2), Color(0xFF912018)) }
        Card(bg = Color(0xFFFFF6F5), border = Color(0xFFF5C9C4)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, null, tint = Color(0xFF912018), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Isu dikesan", fontWeight = FontWeight.SemiBold, color = Color(0xFF912018))
            }
            Text(c.issue, fontSize = 13.sp, color = Body, lineHeight = 19.sp)
        }
        Label("Cadangan pindaan")
        Card(border = Color(0xFFB7E4C7)) { Text(c.suggestion, fontFamily = Serif, fontSize = 14.sp, lineHeight = 22.sp, color = Color(0xFF085D3A)) }
        if (c.basis.isNotBlank()) {
            Label("Asas")
            Text(c.basis, fontSize = 13.sp, color = Body)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = { vm.decisions = vm.decisions + (c.no to "Diabaikan"); vm.detail = null },
                shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, Navy), modifier = Modifier.weight(1f).height(52.dp)
            ) { Text("Abaikan", color = Navy, fontWeight = FontWeight.SemiBold) }
            Button(
                onClick = { vm.decisions = vm.decisions + (c.no to "Diterima"); vm.detail = null },
                shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = Navy),
                modifier = Modifier.weight(1f).height(52.dp)
            ) { Text("Terima pindaan", fontWeight = FontWeight.SemiBold) }
        }
    }
}

// ---------- CARIAN ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(vm: LegalsVM) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.pickContract(it) } }
    val r = vm.search
    Page {
        Text("Carian", fontFamily = Serif, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Kontrak dari Box", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Body)
                Text(if (vm.lastSync.isBlank()) "Dikemas kini automatik" else "Dikemas kini automatik · terakhir ${vm.lastSync}", fontSize = 12.sp, color = Muted)
            }
            IconButton(onClick = { vm.loadCsv() }) { Icon(Icons.Filled.Refresh, contentDescription = "Muat semula", tint = Navy) }
        }
        vm.doc?.let { d ->
            Card(bg = NavySoft, border = Navy) {
                Text("Kontrak dipilih", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Muted)
                Text(d.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Navy)
            }
        }
        if (vm.csvLoading) LinearProgressIndicator(color = Navy, trackColor = LineC, modifier = Modifier.fillMaxWidth())
        vm.csvMsg?.let { Text(it, fontSize = 13.sp, color = Muted) }
        BoxContractList(vm, Tab.CARIAN)
        Text("atau pilih fail dari peranti", fontSize = 13.sp, color = Navy, fontWeight = FontWeight.Medium,
            modifier = Modifier.clickable { picker.launch(pickTypes) }.padding(vertical = 6.dp))
        OutlinedTextField(
            value = vm.query, onValueChange = { vm.query = it },
            placeholder = { Text("Terangkan isu, cth: vendor lewat hantar sistem", color = Muted) },
            leadingIcon = { Icon(Icons.Filled.Search, null, tint = Navy) },
            shape = RoundedCornerShape(12.dp), minLines = 2,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Navy, unfocusedBorderColor = Navy,
                focusedContainerColor = Color.White, unfocusedContainerColor = Color.White
            ),
            modifier = Modifier.fillMaxWidth()
        )
        vm.searchError?.let { ErrorBox(it) }
        if (vm.searching) Busy("Mencari istilah dan klausa berkaitan…")
        else PrimaryButton("Cari", enabled = vm.doc != null && vm.query.isNotBlank()) { vm.runSearch() }
        if (r != null && !vm.searching) {
            if (r.answer.isNotBlank()) Card(border = Navy) {
                Label("Jawapan")
                Text(r.answer, fontSize = 15.sp, lineHeight = 22.sp, color = Ink)
            }
            if (r.terms.isNotEmpty()) {
                Label("Istilah berkaitan dikesan")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    r.terms.forEach {
                        Text(it, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Navy,
                            modifier = Modifier.background(Color(0xFFE7EAF4), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 5.dp))
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().background(Navy, RoundedCornerShape(14.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(r.summary, color = Color.White, fontSize = 13.sp, lineHeight = 19.sp)
                r.steps.forEachIndexed { i, s -> Text("${i + 1}. $s", color = NavyText, fontSize = 13.sp) }
            }
            ReportButtons(vm, forSearch = true)
            Text("${r.clauses.size} klausa berkaitan", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            r.clauses.forEach { c ->
                Card(onClick = { vm.detail = Detail.SearchView(c) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${c.no} · ${c.title}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        if (c.role.isNotBlank()) Text(c.role, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Body,
                            modifier = Modifier.background(Color(0xFFF1EFE8), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 2.dp))
                    }
                    Text(
                        buildAnnotatedString { withStyle(SpanStyle(background = Color(0xFFFEF0C7))) { append(c.quote) } },
                        fontFamily = Serif, fontSize = 13.sp, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun SearchClauseScreen(vm: LegalsVM, c: SearchClause) {
    Page {
        TopBack(c.no, { vm.detail = null })
        Text("Maklumat Carian", fontFamily = Serif, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text("${c.title}${if (c.role.isNotBlank()) " · " + c.role else ""}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Body)
        Label("Petikan kontrak")
        Card { Highlighted(c.quote, c.quote, Color(0xFFFEF0C7), Ink) }
        Label("Kaitan dengan isu")
        Card { Text(c.explanation, fontSize = 14.sp, color = Body, lineHeight = 20.sp) }
        vm.search?.let { Text("Isu: ${it.query}", fontSize = 12.sp, color = Muted) }
    }
}

// ---------- SETTING ----------

@Composable
fun SettingScreen(vm: LegalsVM) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.pickUpload(it) } }
    val years = remember { val y = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR); (y - 5..y + 1).map { it.toString() }.reversed() }
    Page {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("FHSB Contract Search", fontSize = 13.sp, color = Muted)
                Text("Setting", fontFamily = Serif, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                Text("Muat naik kontrak ke dalam pangkalan data", fontSize = 13.sp, color = Muted)
            }
            IconButton(onClick = { vm.detail = Detail.Config }) { Icon(Icons.Filled.Settings, contentDescription = "Konfigurasi", tint = Navy) }
        }
        Text("1. Fail kontrak", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Body)
        FilePickCard(vm.upFile, "Pilih fail kontrak") { picker.launch(pickTypes) }
        Field("2. Nama projek", vm.upName, { vm.upName = it; vm.upState = UploadState.Idle }, "cth: Naik Taraf Sistem SCADA")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Field("3. Versi kontrak", vm.upVer, { vm.upVer = it; vm.upState = UploadState.Idle }, "cth: v1.0", modifier = Modifier.weight(1f))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("4. Tahun", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Body)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    years.forEach { Chip(it, vm.upYear == it) { vm.upYear = it; vm.upState = UploadState.Idle } }
                }
            }
        }
        Card {
            Label("Fail akan dinamakan semula")
            vm.upFile?.let { Text(it.name, fontSize = 12.sp, color = Muted, textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough) }
            Text(vm.newPath, fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = Navy,
                modifier = Modifier.fillMaxWidth().background(NavySoft, RoundedCornerShape(8.dp)).padding(10.dp))
            Text("Format: Tahun / Nama Projek / Versi", fontSize = 12.sp, color = Muted)
        }
        when (val s = vm.upState) {
            is UploadState.Done -> Card(bg = Color(0xFFDCFAE6), border = Color(0xFF9BDDB4)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(32.dp).background(Color(0xFF085D3A), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("5. Fail berjaya dimuat naik", fontWeight = FontWeight.SemiBold, color = Color(0xFF085D3A))
                        Text("Disimpan sebagai ${s.path}", fontSize = 12.sp, color = Color(0xFF085D3A))
                    }
                }
                Text(s.csvNote, fontSize = 12.sp, color = Body)
            }
            is UploadState.Working -> Busy(s.msg)
            is UploadState.Failed -> ErrorBox("5. Muat naik gagal: ${s.msg}")
            UploadState.Idle -> Card(border = Color(0xFFC9C7BF)) {
                Text("5. Belum dimuat naik", fontWeight = FontWeight.SemiBold, color = Body)
                Text(if (vm.uploadReady) "Sedia untuk dimuat naik" else "Lengkapkan fail, nama projek dan versi", fontSize = 12.sp, color = Muted)
            }
        }
        if (vm.upState is UploadState.Done) PrimaryButton("Muat naik fail lain") { vm.resetUpload() }
        else PrimaryButton("Muat naik kontrak", enabled = vm.uploadReady && vm.upState !is UploadState.Working) { vm.upload() }
    }
}

@Composable
fun ConfigScreen(vm: LegalsVM) {
    val p = vm.prefs
    var key by remember { mutableStateOf(p.apiKey) }
    var model by remember { mutableStateOf(p.model) }
    var sLink by remember { mutableStateOf(p.storageLink) }
    var sPass by remember { mutableStateOf(p.storagePass) }
    var cLink by remember { mutableStateOf(p.csvLink) }
    var cPass by remember { mutableStateOf(p.csvPass) }
    var prepBy by remember { mutableStateOf(p.preparedBy) }
    Page {
        TopBack("Konfigurasi", { vm.detail = null })
        Text("Disimpan dalam telefon ini sahaja.", fontSize = 13.sp, color = Muted)
        Field("Kunci API Claude", key, { key = it }, "sk-ant-…", password = true)
        Field("Model Claude", model, { model = it }, "claude-sonnet-5-5")
        Field("Pautan Box – storan kontrak", sLink, { sLink = it }, "https://box…/s/…")
        Field("Kata laluan pautan storan (jika ada)", sPass, { sPass = it }, "", password = true)
        Field("Pautan Box – pangkalan data CSV", cLink, { cLink = it }, "https://box…/s/…")
        Field("Kata laluan pautan CSV (jika ada)", cPass, { cPass = it }, "", password = true)
        Field("Disediakan oleh (untuk laporan)", prepBy, { prepBy = it }, "Nama penuh")
        PrimaryButton("Simpan") {
            p.apiKey = key; p.model = model; p.storageLink = sLink; p.storagePass = sPass
            p.csvLink = cLink; p.csvPass = cPass; p.preparedBy = prepBy
            vm.toast = "Tetapan disimpan"; vm.detail = null; vm.loadCsv()
        }
        OutlinedButton(
            onClick = { vm.checkUpdate(true) }, shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) { Text("Semak kemas kini (build ${BuildConfig.VERSION_CODE})", color = Navy) }
    }
}


// ---------- Pilih kontrak daripada Box ----------

@Composable
fun NewTag() {
    Text("BAHARU", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White,
        modifier = Modifier.padding(end = 6.dp).background(Color(0xFF085D3A), RoundedCornerShape(99.dp)).padding(horizontal = 7.dp, vertical = 2.dp))
}

@Composable
fun BoxContractList(vm: LegalsVM, returnTab: Tab) {
    var open by remember { mutableStateOf<String?>(null) }
    val groups = vm.rows.groupBy { it.col("projek", "project").ifBlank { "(Tanpa nama projek)" } }.toSortedMap()
    val selected = vm.doc?.name
    groups.forEach { (name, list) ->
        Card(onClick = { open = if (open == name) null else name }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).background(NavySoft, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.List, null, tint = Navy, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("${list.size} kontrak", fontSize = 12.sp, color = Muted)
                }
                if (vm.projectHasNew(name)) NewTag()
                Icon(if (open == name) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowRight, null, tint = Muted)
            }
            if (open == name) list.forEach { r ->
                val path = vm.rowPath(r)
                val isSel = selected != null && path.endsWith(selected)
                Column(
                    Modifier.fillMaxWidth().padding(top = 8.dp)
                        .background(if (isSel) NavySoft else Paper, RoundedCornerShape(10.dp))
                        .border(1.dp, if (vm.opening == path || isSel) Navy else LineC, RoundedCornerShape(10.dp))
                        .clickable(enabled = vm.opening == null) { vm.openRow(r, returnTab) }
                        .padding(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(r.col("versi", "version").ifBlank { path.substringAfterLast('/') }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        if (vm.isNew(path)) NewTag()
                        if (isSel) Icon(Icons.Filled.Check, null, tint = Navy, modifier = Modifier.size(18.dp))
                    }
                    Text(listOf(r.col("tahun", "year"), path).filter { it.isNotBlank() }.joinToString(" · "), fontSize = 12.sp, color = Muted)
                    if (vm.opening == path) {
                        Text("Memuat turun daripada Box…", fontSize = 12.sp, color = Navy)
                        LinearProgressIndicator(color = Navy, trackColor = LineC, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
fun BoxPickerScreen(vm: LegalsVM, returnTab: Tab) {
    Page {
        TopBack("Pilih kontrak daripada Box", { vm.detail = null }) {
            IconButton(onClick = { vm.loadCsv() }) { Icon(Icons.Filled.Refresh, contentDescription = "Muat semula", tint = Navy) }
        }
        Text("Storan kontrak FHSB · dikemas kini automatik", fontSize = 13.sp, color = Muted)
        if (vm.csvLoading) LinearProgressIndicator(color = Navy, trackColor = LineC, modifier = Modifier.fillMaxWidth())
        vm.csvMsg?.let { Text(it, fontSize = 13.sp, color = Muted) }
        BoxContractList(vm, returnTab)
    }
}
