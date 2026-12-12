package dev.axiom.launcher

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Date
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext

@Composable
private fun Action(title: String, selected: Boolean = false, click: () -> Unit) {
    Text(title,color=if (selected) AX_BLACK else AX_WHITE,fontSize=13.sp,
        modifier=Modifier.padding(3.dp).background(if (selected) AX_WHITE else AX_TILE,
            RoundedCornerShape(12.dp)).clickable(onClick=click).padding(12.dp))
}

@Composable
internal fun BoxScope.UniverseControlPanel(world: UniverseSession,cam: Camera,close: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    val s = world.stats
    var label by remember { mutableStateOf("") }
    val resolver = LocalContext.current.contentResolver
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri!=null) world.export { resolver.openOutputStream(uri,"wt") }
    }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri!=null) world.importFile { resolver.openInputStream(uri) }
    }
    if (tab==4) Text("＋",Modifier.align(Alignment.Center),color=AX_WHITE,fontSize=20.sp)
    if (confirm) AlertDialog(
        onDismissRequest={ confirm=false },
        title={ Text("Новая вселенная") },
        text={ Text("Текущий мир будет сохранён в архиве. Новый мир начнётся из первичного облака.") },
        confirmButton={ TextButton(onClick={ confirm=false; world.switch(); cam.reset() }) { Text("Создать") } },
        dismissButton={ TextButton(onClick={ confirm=false }) { Text("Отмена") } }
    )
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(.40f)
        .background(AX_PANEL.copy(alpha=.96f),RoundedCornerShape(20.dp)).padding(12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("${s.name}   ·   ${s.tick/60} с   ·   ${s.tps.toInt()} тик/с",
                Modifier.weight(1f),fontFamily=FontFamily.Monospace,color=AX_WHITE,fontSize=12.sp)
            Action("Закрыть",click=close)
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            listOf("Мир","Время","Анализ","История","Материя","Жизнь","Наука","Объекты").forEachIndexed { index,title ->
                Action(title,tab==index) { tab=index }
            }
        }
        if (world.message.isNotBlank()) Text(world.message,color=AX_WHITE,fontSize=12.sp)
        key(tab) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                when (tab) {
                    0 -> {
                        if (s.saved>0) Text("Создан · ${Date(s.created)}\nСнимок · ${Date(s.saved)} · ${s.bytes/1024} КиБ",color=AX_GRAY,fontSize=12.sp)
                        Row {
                            Action("Сохранить") { world.checkpoint() }
                            Action("Новая вселенная") { confirm=true }
                        }
                        Row {
                            Action("Экспорт") { export.launch(s.name+".ax") }
                            Action("Импорт") { load.launch(arrayOf("*/*")) }
                        }
                        OutlinedTextField(label,{ label=it.take(48) },label={ Text("Имя контрольной точки") },singleLine=true)
                        Action("Сохранить копию в архиве") { world.duplicate(label); label="" }
                        Text("Архив · при восстановлении текущий мир сохраняется",color=AX_GRAY,fontSize=12.sp)
                        for (item in world.archives) Action("Восстановить · ${item.title}") {
                            world.switch(item.id)
                            cam.reset()
                        }
                    }
                    1 -> {
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            for (v in listOf(0f,.25f,.5f,1f,2f,4f))
                                Action(if (v==0f) "Пауза" else "$v×",s.speed==v) { world.speed(v) }
                        }
                        Action("Отмотать на 3 с") { world.rewind(3) }
                        Action("Догонять при возврате · до 60 тиков",s.live) { world.live() }
                        Text("Очередь %.2f с · пропущено %.2f с".format(s.backlog,s.dropped),color=AX_GRAY)
                    }
                    2 -> {
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            listOf("Материя","Температура","Плотность","Гравитация").forEachIndexed { i,name ->
                                Action(name,i==cam.field) { cam.field=i }
                            }
                        }
                        Text(listOf("Масштаб пальцами · перетаскивание",
                            "T · 0–3000, логарифмическая шкала","ρ · 0–180 M/L²","|g| · 0–0,04 L/T²")[cam.field],
                            color=AX_GRAY,fontSize=12.sp)
                        Row {
                            Action("В центр") { cam.reset() }
                            Action("Ореолы",cam.glow) { cam.glow = !cam.glow }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            Action("Следы",cam.trails) { cam.trails=!cam.trails }
                            Action("Скорости",cam.vectors) { cam.vectors=!cam.vectors }
                            Action("Меньше движения",cam.reducedMotion) { cam.reducedMotion=!cam.reducedMotion }
                        }
                        Text("Пакетов ${s.count} · тел ${s.bodies} · M %.4f\nΔE %.3g · L %.3g · излучено %.3g".format(
                            s.mass,s.balance,s.angular,s.radiated),color=AX_WHITE,fontSize=12.sp)
                        var selected by remember { mutableIntStateOf(-1) }
                        val primary = s.objects.firstOrNull()
                        if (primary!=null) Action("Найти материю") { cam.center=Offset(primary.x,primary.y) }
                        for (obj in s.objects) {
                            Action(obj.label,obj.id==selected) {
                                selected=obj.id
                                cam.center=Offset(obj.x,obj.y)
                                cam.zoom=(.22/obj.radius).toFloat().coerceIn(.02f,60f)
                            }
                            if (selected==obj.id) {
                                Text(obj.detail,color=AX_WHITE,fontSize=12.sp)
                                if (primary!=null && obj!=primary) Text(obj.orbit(primary,s.gravity),color=AX_GRAY)
                            }
                        }
                    }
                    4 -> {
                        var species by remember { mutableStateOf(MatterMaterial.IRON) }
                        var mass by remember { mutableFloatStateOf(.01f) }
                        var heat by remember { mutableFloatStateOf(300f) }
                        var velocity by remember { mutableFloatStateOf(0f) }
                        Text("Переместите карту под прицел. Воздействия в радиусе 0,09 L.",color=AX_GRAY,fontSize=12.sp)
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            for (name in listOf("Нагреть","Охладить","Импульс"))
                                Action(name) { world.intervene(name,cam.center.x,cam.center.y,species,mass,heat,velocity) }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            for (type in listOf(MatterMaterial.HYDROGEN,MatterMaterial.OXYGEN,MatterMaterial.WATER,
                                    MatterMaterial.IRON,MatterMaterial.SILICATE,MatterMaterial.HELIUM))
                                Action(type.symbol(),type==species) { species=type }
                        }
                        Text("M %.3f · U/M %.5f · Vx %.3f".format(mass,heat*1e-6,velocity),color=AX_WHITE)
                        Slider(mass,{ mass=it },valueRange=.002f.. .1f)
                        Slider(heat,{ heat=it },valueRange=10f..4000f)
                        Slider(velocity,{ velocity=it },valueRange=-.15f.. .15f)
                        Action("Добавить пакет") { world.intervene("Добавить",cam.center.x,cam.center.y,species,mass,heat,velocity) }
                        Text("Компактные объекты · явное внешнее вмешательство",color=AX_GRAY,fontSize=12.sp)
                        var compactMass by remember { mutableFloatStateOf(3f) }
                        Text("M %.2f".format(compactMass),color=AX_WHITE)
                        Slider(compactMass,{ compactMass=it },valueRange=.6f..5f)
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            for(nature in listOf(CelestialNature.BLACK_HOLE,CelestialNature.NEUTRON_STAR,CelestialNature.WHITE_DWARF))
                                Action(nature.title) { world.createCompact(nature,cam.center.x,cam.center.y,compactMass,velocity) }
                        }
                    }
                    7 -> {
                        var recipe by remember { mutableStateOf(BodyRecipe.ROCKY) }
                        var launch by remember { mutableStateOf(LaunchStyle.ORBIT) }
                        val limit=(50.0-s.mass).toFloat().coerceIn(.02f,40f)
                        var amount by remember { mutableFloatStateOf(1f) }
                        Text("Создание объекта в текущем мире",color=AX_WHITE)
                        Text("Переместите камеру к свободному месту. Существующая вселенная сохраняется.",color=AX_GRAY,fontSize=12.sp)
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            for(item in BodyRecipe.entries) Action(item.title,item==recipe) { recipe=item;amount=item.mass.coerceIn(.02f,limit) }
                        }
                        Text(recipe.description,color=AX_GRAY,fontSize=12.sp)
                        Text("Масса %.3f · свободно %.2f".format(amount.coerceAtMost(limit),limit),color=AX_WHITE)
                        Slider(amount.coerceIn(.02f,limit),{ amount=it },valueRange=.02f..maxOf(.021f,limit))
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            for(style in LaunchStyle.entries) Action(style.title,style==launch) { launch=style }
                        }
                        Action("Создать объект") { world.createRecipe(recipe,cam.center.x,cam.center.y,amount.coerceAtMost(limit),launch) }
                    }
                    6 -> {
                        val l=s.learning;val q=s.quantum
                        Text("Оценка G по наблюдениям",color=AX_WHITE)
                        Text("Измерений ${l.samples} · G/G₀ %.4f".format(l.gravity),color=AX_GRAY,fontSize=12.sp)
                        l.relativeError?.let { Text("Относительная ошибка %.2f%%".format(it*100),color=AX_GRAY,fontSize=12.sp) }
                        Text("Наблюдатель не управляет физикой; оценка по центрам групп приближённая.",color=AX_GRAY,fontSize=12.sp)
                        Text("Независимый двухуровневый квантовый эксперимент",color=AX_WHITE)
                        Text("P(0) %.3f · когерентность %.3f · измерений %d".format(q.leftProbability,q.coherence,q.measurements),color=AX_GRAY,fontSize=12.sp)
                        Row { Action("Измерить") { world.quantumMeasure() };Action("Суперпозиция") { world.quantumReset() } }
                    }
                    5 -> {
                        val life=s.civilization
                        Action(if(s.lifeEnabled) "Приостановить жизнь" else "Продолжить эволюцию",s.lifeEnabled) { world.toggleLife() }
                        Text("Колонии ${life.colonies.size} · корабли ${life.ships.size} · вымирания ${life.extinct}",color=AX_WHITE)
                        Text("Поселения ${life.settlements} · перехваты ${life.interceptions} · промахи ${life.misses}",color=AX_GRAY,fontSize=12.sp)
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            Action("Колонизация",s.lifeConfig.colonization) { world.configureLife("colonization") }
                            Action("Защита",s.lifeConfig.defense) { world.configureLife("defense") }
                            Action("Маршруты",s.lifeConfig.routes) { world.configureLife("routes") }
                            Action("Обучение",s.lifeLearning) { world.configureLife("learning") }
                            Action("Темп ${s.lifeConfig.pace}×") { world.configureLife("pace") }
                        }
                        for(c in life.colonies) Text("${civilizationNames[c.faction]} · AX-${c.bodyId} · население ${c.population.toLong()} · технологии %.2f".format(c.technology),color=AX_WHITE,fontSize=12.sp)
                        for(line in life.history.asReversed()) Text(line,color=AX_GRAY,fontSize=12.sp)
                    }
                    3 -> {
                        if (s.history.isEmpty()) Text("Устойчивые скопления пока не обнаружены",color=AX_GRAY)
                        for (line in s.history.asReversed()) Text(line,Modifier.padding(4.dp),color=AX_WHITE,fontSize=13.sp)
                    }
                }
            }
        }
    }
}
