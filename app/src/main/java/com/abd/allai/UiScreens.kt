package com.abd.allai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ModelsScreen(vm: AppViewModel) {
    var pendingDownload by remember { mutableStateOf<AiModel?>(null) }
    var pendingDelete by remember { mutableStateOf<AiModel?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(Modifier.padding(14.dp)) {
                Text("هاتفك", fontWeight = FontWeight.Bold, color = Gold, fontSize = 17.sp)
                Spacer(Modifier.height(6.dp))
                Text(
                    "الذاكرة (RAM): ${String.format(Locale.US, "%.1f", vm.ramGb)} GB • " +
                        "التخزين المتاح: ${formatBytes(vm.freeStorageBytes)}",
                    color = TextMain, fontSize = 15.sp
                )
                Text(
                    "النموذج الموصى به لهاتفك: ${vm.recommendedModel.nameEn} (${vm.recommendedModel.nameAr})",
                    color = Teal, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "نزّل النموذج مرة واحدة فقط (يُفضَّل على Wi-Fi)، وبعدها يعمل التطبيق " +
                        "بالكامل دون إنترنت ودون حساب أو اشتراك. التنزيل قابل للإيقاف والاستئناف.",
                    color = TextMuted, fontSize = 14.sp
                )
            }
        }

        ModelCatalog.models.forEach { model ->
            ModelCard(
                vm = vm,
                model = model,
                onDownloadClick = {
                    if (vm.ramGb < model.recommendedRamGb - 0.5) {
                        pendingDownload = model
                    } else {
                        vm.startDownload(model)
                    }
                },
                onDeleteClick = { pendingDelete = model }
            )
        }
        Spacer(Modifier.height(8.dp))
    }

    pendingDownload?.let { model ->
        AlertDialog(
            onDismissRequest = { pendingDownload = null },
            title = { Text("تنبيه: هاتف أضعف من الموصى به") },
            text = {
                Text(
                    "نموذج ${model.nameEn} يحتاج عادة RAM لا تقل عن ${model.recommendedRamGb} GB، " +
                        "وهاتفك ${String.format(Locale.US, "%.1f", vm.ramGb)} GB. قد يعمل ببطء شديد " +
                        "أو يفشل تحميله أو يُغلق التطبيق. يمكنك المحاولة على أي حال، " +
                        "أو اختيار نموذج أخف."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDownload = null
                    vm.startDownload(model)
                }) { Text("تنزيل على أي حال") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDownload = null }) { Text("إلغاء") }
            }
        )
    }

    pendingDelete?.let { model ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("حذف النموذج؟") },
            text = {
                Text(
                    "سيُحذف ${model.nameEn} (${formatBytes(model.sizeBytes)}) من الهاتف، " +
                        "وستحتاج تنزيله مجددًا لاستخدامه."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    vm.deleteModel(model)
                }) { Text("حذف") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("إلغاء") }
            }
        )
    }
}

@Composable
private fun ModelCard(
    vm: AppViewModel,
    model: AiModel,
    onDownloadClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val state = vm.modelStates[model.id] ?: ModelState.NotDownloaded
    val isActive = vm.activeModelId == model.id
    val isRecommended = vm.recommendedModel.id == model.id

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) Color(0xFF17352B) else SurfaceCard
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "${model.nameAr} — ${model.nameEn}",
                        fontWeight = FontWeight.Bold, color = TextMain, fontSize = 17.sp
                    )
                    Text(model.tagline, color = TextMuted, fontSize = 13.sp)
                }
                if (isRecommended) {
                    Text("موصى به لهاتفك", color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "الحجم: ${formatBytes(model.sizeBytes)} • RAM موصى بها: ${model.recommendedRamGb} GB فأكثر",
                color = TextMain, fontSize = 14.sp
            )
            Text(model.capabilities, color = TextMuted, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))

            when (state) {
                ModelState.NotDownloaded -> {
                    Button(onClick = onDownloadClick) {
                        Icon(Icons.Filled.Download, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تنزيل (${formatBytes(model.sizeBytes)})")
                    }
                }
                is ModelState.Partial -> {
                    Text(
                        "تنزيل متوقف عند ${formatBytes(state.bytes)} من ${formatBytes(model.sizeBytes)}",
                        color = Gold, fontSize = 14.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { (state.bytes.toFloat() / model.sizeBytes).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = Gold
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onDownloadClick) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("استئناف التنزيل")
                        }
                        OutlinedButton(onClick = onDeleteClick) { Text("حذف الجزء المنزّل") }
                    }
                }
                is ModelState.Downloading -> {
                    val p = state.progress
                    Text(
                        "جارٍ التنزيل: ${p.percent}% • ${formatBytes(p.downloadedBytes)} / " +
                            "${formatBytes(p.totalBytes)} • ${formatSpeed(p.bytesPerSec)}",
                        color = Teal, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { p.fraction },
                        modifier = Modifier.fillMaxWidth(),
                        color = Teal
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { vm.pauseDownload(model) }) {
                        Icon(Icons.Filled.Pause, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("إيقاف مؤقت")
                    }
                }
                ModelState.Ready -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = Teal,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (isActive) "منزّل ونشط الآن — يعمل دون إنترنت"
                            else "منزّل وجاهز — يعمل دون إنترنت",
                            color = Teal, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!isActive) {
                            Button(onClick = { vm.selectModel(model) }) { Text("اختيار هذا النموذج") }
                        } else {
                            Button(onClick = { vm.tab = Tab.CHAT }) { Text("ابدأ المحادثة") }
                        }
                        OutlinedButton(
                            onClick = onDeleteClick,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = Color(0xFFFFB4A2)
                            )
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("حذف")
                        }
                    }
                }
                is ModelState.Failed -> {
                    Text(state.message, color = Color(0xFFFFB4A2), fontSize = 14.sp)
                    if (state.partialBytes > 0) {
                        Text(
                            "الجزء المنزّل محفوظ: ${formatBytes(state.partialBytes)} — الاستئناف يكمل منه.",
                            color = TextMuted, fontSize = 13.sp
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onDownloadClick) { Text("استئناف / إعادة المحاولة") }
                        OutlinedButton(onClick = onDeleteClick) { Text("حذف") }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: AppViewModel) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(Modifier.padding(14.dp)) {
                Text("حالة المحرك", fontWeight = FontWeight.Bold, color = Gold, fontSize = 17.sp)
                Spacer(Modifier.height(6.dp))
                Text(engineStatusText(vm), color = TextMain, fontSize = 15.sp)
                (vm.engineState as? EngineState.Failed)?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it.message, color = Color(0xFFFFB4A2), fontSize = 14.sp)
                }
                Spacer(Modifier.height(10.dp))
                Button(onClick = { vm.retryEngine() }) { Text("إعادة تحميل النموذج") }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(Modifier.padding(14.dp)) {
                Text("المعالج", fontWeight = FontWeight.Bold, color = Gold, fontSize = 17.sp)
                Text(
                    "GPU أسرع عادة، وCPU أكثر توافقًا. «تلقائي» يجرّب GPU ثم يرجع إلى CPU عند الفشل.",
                    color = TextMuted, fontSize = 13.sp
                )
                Spacer(Modifier.height(8.dp))
                BackendPref.entries.forEach { pref ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = vm.backendPref == pref,
                            onClick = { vm.setBackendPref(pref) }
                        )
                        Text(pref.title, color = TextMain, fontSize = 15.sp)
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(Modifier.padding(14.dp)) {
                Text("درجة الإبداع", fontWeight = FontWeight.Bold, color = Gold, fontSize = 17.sp)
                Text(
                    "قيمة منخفضة = إجابات أدق وأكثر ثباتًا. قيمة مرتفعة = تنوّع وإبداع أكبر مع احتمال أخطاء أكثر.",
                    color = TextMuted, fontSize = 13.sp
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "الحالية: ${(vm.temperature * 100).roundToInt() / 100.0}",
                    color = TextMain, fontSize = 15.sp
                )
                Slider(
                    value = vm.temperature,
                    onValueChange = { vm.setTemperature(it) },
                    onValueChangeFinished = { vm.applyTemperature() },
                    valueRange = 0f..1.5f,
                    steps = 14
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("دقيق", color = TextMuted, fontSize = 12.sp)
                    Text("متوازن", color = TextMuted, fontSize = 12.sp)
                    Text("مبدع", color = TextMuted, fontSize = 12.sp)
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(Modifier.padding(14.dp)) {
                Text("البيانات", fontWeight = FontWeight.Bold, color = Gold, fontSize = 17.sp)
                Text(
                    "سجل المحادثة محفوظ على هاتفك فقط (${vm.messages.size} رسالة).",
                    color = TextMuted, fontSize = 13.sp
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { vm.clearHistory() },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = Color(0xFFFFB4A2)
                    )
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("مسح سجل المحادثة")
                }
            }
        }
    }
}

@Composable
fun AboutScreen(vm: AppViewModel) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AboutCard(
            "عبد AI — الإصدار 1.3",
            "ذكاء اصطناعي شامل يعمل بالكامل على هاتفك: محادثة عربية، أوضاع تخصصية، " +
                "صور وملفات نصية، إدخال صوتي ونطق الردود.\n\n" +
                "مجاني بالكامل: لا اشتراك ولا مفاتيح API مدفوعة. الإنترنت " +
                "يُستخدم لتنزيل النموذج مرة واحدة، واختياريًا لتوليد صور " +
                "المشاهد عبر Cloudflare المجاني الخاص بك."
        )
        AboutCard(
            "الحل الهجين — ثلاث طبقات (جديد في 1.3)",
            "1) Cloudflare (مجاني): اكتب وصف المشهد فيولّد Worker الخاص " +
                "بك صور المشاهد بنموذج FLUX ضمن الحصة المجانية 10,000 " +
                "Neurons يوميًا — نحو 57 صورة أو 7–14 فيديو يوميًا، وعند " +
                "نفادها تتوقف الطلبات دون فاتورة. رابط الـWorker ومفتاحه " +
                "تكتبهما أنت ويُحفظان على هاتفك فقط.\n" +
                "2) الهاتف: تحريك الصور بالكود حسب وصف الحركة، موسيقى " +
                "مدمجة أو صوتك، ورندر MP4 محليًا في Movies/AbdAI.\n" +
                "3) جسر Flow (Veo): التطبيق يجهّز برومبت Veo احترافيًا من " +
                "وصفك وينسخه ويفتح Flow في متصفحك؛ تولّد بنفسك ثم تستورد " +
                "المقطع هنا لإضافة الصوت والحفظ. رصيد Flow 50 يوميًا " +
                "محفوظ لقنواتك والمقطع 10 كريديت.\n\n" +
                "حدود صريحة: صور Cloudflare منفصلة فالشخصية قد تتغير " +
                "قليلًا بين المشاهد — ليس اتساق Veo. الشخصيات في كل " +
                "البرومبتات شباب أو أطفال فقط. وبدون إنترنت يبقى التحريك " +
                "المحلي على صور هاتفك يعمل كما هو."
        )
        AboutCard(
            "أدوات فيديو محلية — التحريك بالوصف (جديد في 1.2)",
            "من تبويب «فيديو»: اختر صورة أو أكثر واكتب «وصف الحركة» — مثل " +
                "«تقترب ثم تهتز وترقص وتدور وتقفز ثم تبتعد» — فيحرّك التطبيق " +
                "الصورة بالكود بالترتيب نفسه: اقتراب/ابتعاد، تحريك يمينًا ويسارًا " +
                "وأعلى وأسفل، اهتزاز، رقص، قفز، دوران ودورة كاملة، انقلاب، " +
                "تمايل، نبض، ظهور وتلاشٍ، مع «ببطء/بسرعة» و«مرتين». تظهر " +
                "الحركات المفهومة كشرائح قبل الرندر، وترك الوصف فارغًا يعطي " +
                "حركة زوم وانسياب عادية (Ken Burns). بأبعاد عمودية أو مربعة أو " +
                "أفقية، مع موسيقى مدمجة (4 أنماط) أو ملف صوتي من عندك، ويُحفظ " +
                "الناتج في Movies/AbdAI مع فتح ومشاركة.\n\n" +
                "حد صريح: هذا تحريك للصورة كاملة بالكود حسب وصفك، وليس تحريك " +
                "أجزاء الجسم ولا توليد مشاهد من نص مثل Veo."
        )
        AboutCard(
            "الخصوصية",
            "أسئلتك وصورك وملفاتك وسجل محادثاتك لا تغادر هاتفك أبدًا. لا توجد خوادم " +
                "ولا تتبّع ولا إعلانات. النموذج نفسه محفوظ داخل مساحة التطبيق الخاصة على الجهاز."
        )
        AboutCard(
            "النماذج والمحرك والتراخيص",
            "• Qwen3 0.6B — نموذج نصي خفيف (Apache-2.0)\n" +
                "• Gemma 4 E2B / E4B — نماذج متعددة الوسائط: نص وصورة وصوت (Apache-2.0)\n" +
                "• محرك الاستدلال: LiteRT-LM من Google (Apache-2.0)\n\n" +
                "كلها مفتوحة الترخيص، وتُوزَّع النماذج عبر Hugging Face (litert-community) " +
                "دون بوابة أو رمز وصول."
        )
        AboutCard(
            "حدود صريحة",
            "النموذج الذي يعمل على الهاتف أضعف من النماذج السحابية الكبيرة، وقد يخطئ أو " +
                "يخترع معلومات — تحقق دائمًا من الأمور المهمة (طبية، قانونية، مالية، دينية) " +
                "من مصادر موثوقة.\n\n" +
                "السرعة وجودة الرد تعتمد على قوة هاتفك وذاكرته: النموذج الخفيف أسرع على " +
                "الهواتف الضعيفة، وGemma 4 E2B هو التوازن الموصى به لمعظم الهواتف."
        )
        Text(
            "صُنع لعبد — يعمل على جهازك، وبياناتك لك وحدك.",
            color = Gold,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun AboutCard(title: String, body: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, fontWeight = FontWeight.Bold, color = Gold, fontSize = 17.sp)
            Spacer(Modifier.height(6.dp))
            Text(body, color = TextMain, fontSize = 15.sp, lineHeight = 23.sp)
        }
    }
}
