package app.evafiles.android

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal data class NetworkSession(val share: NetworkShare, val password: String)
internal data class SmbSearchRun(val generation: Int, val wifiId: String)
internal fun acceptsSmbResult(run: SmbSearchRun, current: SmbSearchRun?, currentWifiId: String?) =
    run == current && run.wifiId == currentWifiId
internal fun addSmbResult(current: List<String>, address: String): List<String> =
    if (address in current || current.size >= 30) current else current + address

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NetworkPicker(backend: NetworkStorage, onDismiss: ()->Unit, onOpen: (NetworkSession)->Unit) {
    val scope=rememberCoroutineScope()
    val feedback=rememberFileFeedback()
    val view=LocalView.current
    var saved by remember { mutableStateOf(emptyList<NetworkShare>()) }
    var wifiId by remember { mutableStateOf(backend.currentWifiNetworkId()) }
    var found by remember { mutableStateOf(emptyList<String>()) }
    var searchRun by remember { mutableStateOf<SmbSearchRun?>(null) }
    var searchGeneration by remember { mutableIntStateOf(0) }
    var searchFinished by remember { mutableStateOf(false) }
    var searchProblem by remember { mutableStateOf<String?>(null) }
    var form by remember { mutableStateOf<NetworkShare?>(null) }
    var password by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    var plain by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<NetworkShare?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var manage by remember { mutableStateOf(false) }
    var savedAll by remember { mutableStateOf(emptyList<NetworkShare>()) }
    var pendingPin by remember { mutableStateOf<NetworkShare?>(null) }
    fun pin(s:NetworkShare) {
        note=try { backend.pinToCurrentWifi(s); "Папка привязана к текущему Wi-Fi." }
        catch(_:Exception) { "Не удалось определить Wi-Fi. Проверь подключение, разрешение на точную геопозицию и геолокацию." }
    }
    val permissions=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        pendingPin?.let(::pin)
        pendingPin=null
    }
    fun reload() { saved=backend.visible(); if(manage) savedAll=backend.saved() }
    fun edit(s:NetworkShare) { searchRun=null; form=s; password=""; port=s.port.toString(); note=null; plain=false }
    LaunchedEffect(backend) {
        while(true) {
            val current = backend.currentWifiNetworkId()
            if (wifiId != current) {
                val hadSearch = searchRun != null || searchFinished
                wifiId = current
                searchRun = null
                searchFinished = false
                found = emptyList()
                if (hadSearch) searchProblem = "Сеть изменилась. Запусти поиск ещё раз."
            }
            reload()
            delay(800)
        }
    }
    fun beginSearch() {
        val current = backend.currentWifiNetworkId()
        wifiId = current
        found = emptyList()
        searchFinished = false
        if(current == null) {
            searchProblem = "Подключись к Wi-Fi и повтори поиск."
            return
        }
        searchProblem = null
        searchRun = SmbSearchRun(++searchGeneration, current)
    }
    LaunchedEffect(backend, searchRun) {
        val captured = searchRun ?: return@LaunchedEffect
        fun fail() {
            if (searchRun == captured) {
                searchProblem = "Поиск не запустился. Повтори или введи адрес вручную."
                searchRun = null
            }
        }
        val listener = try {
            backend.discover(onError={ scope.launch { fail() } }) { address ->
                scope.launch {
                    if (acceptsSmbResult(captured, searchRun, backend.currentWifiNetworkId()))
                        found = addSmbResult(found, address)
                }
            }
        } catch (_: RuntimeException) { fail(); return@LaunchedEffect }
        try {
            delay(8000)
            if (searchRun == captured) {
                searchFinished = true
                searchRun = null
            }
        } finally { runCatching { listener.close() } }
    }
    val selected=form
    AlertDialog(onDismissRequest={if(!loading)onDismiss()},title={Text(if(selected==null) "Сеть" else "Подключение "+selected.protocol.name)},
        text={ Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            note?.let { Text(it, style=MaterialTheme.typography.bodySmall) }
            if(selected==null) {
                Button(enabled=searchRun==null, onClick={beginSearch()},
                    modifier=Modifier.fillMaxWidth()) { Text("Найти устройства в сети") }
                if(searchRun!=null) {
                    LinearProgressIndicator(modifier=Modifier.fillMaxWidth())
                    Text("Ищу SMB-серверы в текущем Wi-Fi…", style=MaterialTheme.typography.bodySmall)
                }
                searchProblem?.let { Text(it, style=MaterialTheme.typography.bodySmall) }
                if(searchFinished && found.isEmpty())
                    Text("Ни один SMB-сервер не отозвался. Попробуй ввести IP или имя вручную.", style=MaterialTheme.typography.bodySmall)
                if(found.isNotEmpty()) Text("Найденные SMB-серверы",style=MaterialTheme.typography.titleSmall)
                found.forEach { address -> TextButton(onClick={
                    searchRun=null
                    edit(NetworkShare(label=address,protocol=NetworkProtocol.SMB,host=address))
                }) { Text(address) } }
                TextButton(onClick={
                    searchRun=null
                    edit(NetworkShare(label="",protocol=NetworkProtocol.SMB,host=""))
                }) { Text("Ввести IP или имя SMB-сервера") }
                Text("Сохранённые папки",style=MaterialTheme.typography.titleSmall)
                if(saved.isEmpty()) Text("В этой сети нет сохранённых папок.",style=MaterialTheme.typography.bodySmall)
                saved.forEach { s ->
                    Column(Modifier.fillMaxWidth().combinedClickable(onClick={edit(s)},onLongClick={feedback.signal(view,FileCue.HOLD); menu=s},hapticFeedbackEnabled=false).padding(vertical=7.dp)) {
                        Text(s.label); Text(s.protocol.name+" · "+s.host,style=MaterialTheme.typography.bodySmall)
                    }
                }
                TextButton(onClick={manage=!manage; reload()}) { Text(if(manage) "Закрыть управление ярлыками" else "Управление ярлыками") }
                if(manage) savedAll.filter { all -> saved.none { it.id==all.id } }.forEach { s ->
                    TextButton(onClick={ menu=s }) { Text(s.label+" · вне своей сети") }
                }
                NetworkProtocol.entries.filterNot { it==NetworkProtocol.SMB }.forEach { protocol ->
                    TextButton(onClick={searchRun=null; edit(NetworkShare(label="",protocol=protocol,host=""))}) { Text("Добавить "+protocol.name) }
                }
            } else {
                val s=selected
                OutlinedTextField(s.host,{form=s.copy(host=it)},label={Text("Адрес сервера")},singleLine=true)
                OutlinedTextField(port,{port=it.filter(Char::isDigit).take(5)},label={Text("Порт")},singleLine=true)
                OutlinedTextField(s.user,{form=s.copy(user=it)},label={Text("Пользователь")},singleLine=true)
                OutlinedTextField(password,{password=it},label={Text("Пароль, только на эту сессию")},singleLine=true,visualTransformation=PasswordVisualTransformation())
                OutlinedTextField(s.root,{form=s.copy(root=it)},label={Text(if(s.protocol==NetworkProtocol.SMB) "Общая папка (необязательно)" else "Начальная папка")},singleLine=true)
                OutlinedTextField(s.label,{form=s.copy(label=it)},label={Text("Название (необязательно)")},singleLine=true)
                if(s.protocol==NetworkProtocol.SFTP) OutlinedTextField(s.expectedHostKey.orEmpty(),{form=s.copy(expectedHostKey=it)},label={Text("Доверенный отпечаток SSH SHA256:…")},singleLine=true)
                if(s.protocol==NetworkProtocol.FTP) Row { Checkbox(plain,{plain=it}); Text("FTP отправляет пароль и файлы без шифрования.",Modifier.padding(top=8.dp)) }
            }
        } },
        confirmButton={
            if(selected!=null) Button(enabled=!loading && selected.host.isNotBlank() && (selected.protocol!=NetworkProtocol.FTP || plain), onClick={
                val tcp=port.toIntOrNull()
                if(tcp==null || tcp !in 1..65535) note="Введи корректный порт."
                else if(selected.protocol==NetworkProtocol.SFTP && !selected.expectedHostKey.orEmpty().trim().startsWith("SHA256:")) note="Нужен доверенный отпечаток SSH."
                else {
                    val s=selected.copy(host=selected.host.trim(),port=tcp,label=selected.label.trim().ifBlank {selected.host.trim()},user=selected.user.trim(),root=selected.root.trim(),expectedHostKey=selected.expectedHostKey?.trim())
                    val secret=password
                    loading=true; note=null
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { backend.list(s,emptyList(),secret) }
                            if(s.root.isNotBlank() || s.protocol!=NetworkProtocol.SMB) backend.save(s)
                            onOpen(NetworkSession(s,secret))
                        } catch(c:CancellationException) { throw c } catch(_:Exception) {
                            note="Не удалось подключиться. Проверь адрес, папку, пароль и ключ сервера."
                        } finally { loading=false }
                    }
                }
            }) { Text(if(loading) "Подключаюсь…" else "Подключить") }
        },
        dismissButton={ TextButton(onClick={ if(selected!=null){form=null; note=null; password=""} else onDismiss() },enabled=!loading) { Text(if(selected!=null) "Назад" else "Закрыть") } }
    )
    menu?.let { s -> AlertDialog(onDismissRequest={menu=null},title={Text(s.label)},text={Column{
        if(s.wifiKey==null || saved.any{it.id==s.id}) TextButton(onClick={menu=null
            if(backend.currentWifiKey()!=null) { pin(s); reload() }
            else {
                pendingPin=s
                permissions.launch(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION,android.Manifest.permission.ACCESS_FINE_LOCATION))
            }
        }) { Text("Привязать к текущему Wi-Fi") }
        if(s.wifiKey!=null) TextButton(onClick={ backend.save(s.copy(wifiKey=null)); reload(); menu=null }) { Text("Снять привязку") }
        TextButton(onClick={ backend.remove(s.id); reload(); menu=null }) { Text("Удалить ярлык") }
    }},confirmButton={TextButton(onClick={menu=null}){Text("Закрыть")}}) }
}
