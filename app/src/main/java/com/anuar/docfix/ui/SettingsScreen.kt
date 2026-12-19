package com.anuar.docfix.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anuar.docfix.data.Box
import com.anuar.docfix.data.ClaudeClient
import com.anuar.docfix.data.Prefs
import com.anuar.docfix.data.Updater
import com.anuar.docfix.ui.components.*
import com.anuar.docfix.ui.theme.Mono
import com.anuar.docfix.ui.theme.Neon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf(prefs.apiKey) }
    var show by remember { mutableStateOf(false) }
    var model by remember { mutableStateOf(prefs.model) }
    var lang by remember { mutableStateOf(prefs.language) }
    var userName by remember { mutableStateOf(prefs.userName) }
    var boxLink by remember { mutableStateOf(prefs.boxLink) }
    var boxPass by remember { mutableStateOf(prefs.boxPass) }
    var boxFolder by remember { mutableStateOf(prefs.boxFolder) }
    var boxStatus by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    fun save() {
        prefs.apiKey = key
        prefs.model = model
        prefs.language = lang
        prefs.userName = userName
        prefs.boxLink = boxLink
        prefs.boxPass = boxPass
        prefs.boxFolder = boxFolder
    }

    Column(Modifier.fillMaxSize()) {
        HudTopBar("TETAPAN", "Claude API · Model · Bahasa", onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            HudCard(Modifier.fillMaxWidth()) {
                SectionLabel("CLAUDE API KEY")
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = key, onValueChange = { key = it }, singleLine = true,
                    placeholder = { Text("sk-ant-api03-...") },
                    leadingIcon = { Icon(Icons.Filled.Key, null, tint = Neon.Cyan) },
                    trailingIcon = {
                        IconButton(onClick = { show = !show }) {
                            Icon(if (show) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, "Tunjuk", tint = Neon.Dim)
                        }
                    },
                    visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                    colors = neonFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NeonButton("SIMPAN", Modifier.weight(1f), Icons.Filled.Save, filled = true) {
                        save(); status = "✓ Tetapan disimpan"
                    }
                    NeonButton("UJI", Modifier.weight(1f), Icons.Filled.NetworkCheck, Neon.Green, enabled = !testing && key.isNotBlank()) {
                        save()
                        scope.launch {
                            testing = true
                            status = "Menghubungi Claude…"
                            status = try {
                                val r = ClaudeClient(key.trim(), model.trim()).send(
                                    "Jawab dengan satu perkataan.",
                                    JSONArray().put(ClaudeClient.text("Balas: SEDIA")), 20
                                )
                                "✓ Berjaya! Claude membalas: ${r.trim().take(40)}"
                            } catch (e: Exception) {
                                "✗ ${e.message}"
                            }
                            testing = false
                        }
                    }
                }
                status?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = if (it.startsWith("✗")) Neon.Red else Neon.Green, fontFamily = Mono, fontSize = 12.sp)
                }
            }

            HudCard(Modifier.fillMaxWidth(), accent = Neon.Violet) {
                SectionLabel("MODEL CLAUDE", Neon.Violet)
                Spacer(Modifier.height(8.dp))
                Prefs.MODELS.forEach { (id, desc) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        NeonChip(id, model == id, Neon.Violet) { model = id }
                        Spacer(Modifier.width(8.dp))
                        Text(desc, color = Neon.Dim, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = model, onValueChange = { model = it }, singleLine = true,
                    label = { Text("Atau taip ID model lain") }, colors = neonFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            HudCard(Modifier.fillMaxWidth(), accent = Neon.Green) {
                SectionLabel("STORAN BOX SYARIKAT", Neon.Green)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = boxLink, onValueChange = { boxLink = it }, singleLine = true,
                    label = { Text("Pautan kongsi Box") }, colors = neonFieldColors(), modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = boxPass, onValueChange = { boxPass = it }, singleLine = true,
                    label = { Text("Kata laluan pautan (jika ada)") }, visualTransformation = PasswordVisualTransformation(),
                    colors = neonFieldColors(), modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = boxFolder, onValueChange = { boxFolder = it }, singleLine = true,
                    label = { Text("Folder simpanan dalam Box") }, colors = neonFieldColors(), modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                NeonButton("UJI BOX", icon = Icons.Filled.NetworkCheck, accent = Neon.Green, compact = true) {
                    save()
                    scope.launch {
                        boxStatus = "Menghubungi Box…"
                        boxStatus = try {
                            val n = withContext(Dispatchers.IO) { Box.list(boxLink, boxPass, "") }.size
                            "✓ Box disambung — $n item di folder utama"
                        } catch (e: Exception) { "✗ ${e.message}" }
                    }
                }
                boxStatus?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, color = if (it.startsWith("✗")) Neon.Red else Neon.Green, fontFamily = Mono, fontSize = 12.sp)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Fail diperbaiki disimpan ke: ${boxFolder.ifBlank { "DocFix" }}/<tahun-bulan>/<nama dokumen>/",
                    color = Neon.Dim, fontSize = 11.sp
                )
            }

            HudCard(Modifier.fillMaxWidth(), accent = Neon.Magenta) {
                SectionLabel("NAMA PAPARAN", Neon.Magenta)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = userName, onValueChange = { userName = it }, singleLine = true,
                    label = { Text("Nama untuk sapaan di Ringkasan") }, colors = neonFieldColors(), modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                SectionLabel("BAHASA PENJELASAN KOMEN", Neon.Magenta)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Bahasa Melayu", "English").forEach { l ->
                        NeonChip(l, lang == l, Neon.Magenta) { lang = l }
                    }
                }
            }

            HudCard(Modifier.fillMaxWidth(), accent = Neon.Green) {
                SectionLabel("KEMAS KINI APPS", Neon.Green)
                Spacer(Modifier.height(6.dp))
                Text("Versi semasa: build ${Updater.currentBuild}", color = Neon.Text, fontFamily = Mono, fontSize = 12.sp)
                Text("Apps menyemak kemas kini secara automatik setiap kali dibuka.", color = Neon.Dim, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                NeonButton("SEMAK KEMAS KINI", icon = Icons.Filled.SystemUpdate, accent = Neon.Green, compact = true) {
                    Updater.check(ctx, manual = true)
                }
            }

            HudCard(Modifier.fillMaxWidth(), accent = Neon.Amber) {
                SectionLabel("PANDUAN: CARA DAPATKAN CLAUDE API KEY", Neon.Amber)
                Spacer(Modifier.height(8.dp))
                val steps = listOf(
                    "Buka console.anthropic.com di pelayar dan daftar / log masuk.",
                    "Pergi ke Settings › API Keys, tekan 'Create Key', beri nama (cth: DocFix).",
                    "Salin key (bermula dengan sk-ant-...). Key hanya dipaparkan sekali.",
                    "Tambah kredit di bahagian Billing (penggunaan API dicaj ikut token).",
                    "Tampal key di ruang atas, tekan SIMPAN, kemudian UJI."
                )
                steps.forEachIndexed { i, s ->
                    Row(Modifier.padding(vertical = 3.dp)) {
                        Text("${i + 1}.", color = Neon.Amber, fontFamily = Mono, fontSize = 13.sp, modifier = Modifier.width(22.dp))
                        Text(s, color = Neon.Text, fontSize = 13.sp, lineHeight = 18.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Keselamatan: key disimpan dalam telefon ini sahaja dan dihantar terus ke api.anthropic.com. " +
                        "Jangan kongsi key anda. Dokumen yang disemak AI dihantar ke Claude — elakkan maklumat sulit.",
                    color = Neon.Dim, fontSize = 11.sp, lineHeight = 16.sp
                )
            }
        }
    }
}
