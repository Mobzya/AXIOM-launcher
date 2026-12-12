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
            listOf("Мир","Время","Анализ","История").forEachIndexed { index,title ->
                Action(title,tab==index) { tab=index }
            }
        }
        if (world.message.isNotBlank()) Text(world.message,color=AX_WHITE,fontSize=12.sp)
        key(tab) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                when (tab) {
                    0 -> {
                        if (s.saved>0) Text("Снимок · ${Date(s.saved)}",color=AX_GRAY,fontSize=12.sp)
                        Row {
                            Action("Сохранить") { world.checkpoint() }
                            Action("Новая вселенная") { confirm=true }
                        }
                        Text("Архив · при восстановлении текущий мир сохраняется",color=AX_GRAY,fontSize=12.sp)
                        for (id in world.archives) Action("Восстановить AX-${id.take(6)}") {
                            world.switch(id)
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
                        Text("Пакетов ${s.count} · тел ${s.bodies} · M %.4f\nΔE %.3g · L %.3g · излучено %.3g".format(
                            s.mass,s.balance,s.angular,s.radiated),color=AX_WHITE,fontSize=12.sp)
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
