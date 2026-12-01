package app.solina.refuge.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.solina.refuge.core.fa
import app.solina.refuge.core.storage.ItemKind
import app.solina.refuge.core.storage.VaultItem
import app.solina.refuge.core.storage.formatIban
import app.solina.refuge.core.storage.maskCardNumber
import app.solina.refuge.core.storage.maskIban
import app.solina.refuge.scan.formatCardNumber
import app.solina.refuge.ui.components.CLIPBOARD_CLEAR_MILLIS
import app.solina.refuge.ui.components.Card
import app.solina.refuge.ui.components.IconAction
import app.solina.refuge.ui.components.Mono
import app.solina.refuge.ui.components.Pill
import app.solina.refuge.ui.components.SIcon
import app.solina.refuge.ui.components.copySensitive
import app.solina.refuge.ui.theme.Refuge
import app.solina.refuge.ui.theme.RefugeIcons

/**
 * بخش اختصاصی «کارت‌های بانکی»: فقط ورودی‌های [ItemKind.Card] خزانه را نشان می‌دهد.
 *
 * فهرست: نام بانک، دارنده، شمارهٔ ماسک‌شده (•••• + ۴ رقم آخر) و جست‌وجو.
 * جزئیات: هر فیلد حساس (شماره، CVV2، PIN، شبا، شماره حساب) پیش‌فرض پنهان است و
 * با چشم جداگانه باز می‌شود؛ کپی با همان مکانیزم تایمردار [copySensitive] انجام
 * می‌شود و پس از زمان تنظیم‌شده کلیپ‌بورد پاک می‌شود. حذف از همان مسیر سطل زبالهٔ
 * خزانه است ([onDelete] همان repo.delete است)؛ مسیر حذف تازه‌ای ساخته نشده.
 * افزودن/ویرایش از همین‌جا به EditScreen می‌رود و در این فایل ویرایشگری نیست.
 */
@Composable
fun BankCardsScreen(
    items: List<VaultItem>,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onDelete: (String) -> Unit,
    trashedCount: Int = 0,
    onOpenTrash: () -> Unit = {},
    onToast: (String) -> Unit = {},
    clipboardClearMillis: Long = CLIPBOARD_CLEAR_MILLIS,
) {
    val c = Refuge.colors
    val str = Refuge.strings
    var query by remember { mutableStateOf("") }
    var selectedId by remember { mutableStateOf<String?>(null) }

    val cards = remember(items, query) {
        val q = query.trim()
        items.filter { item ->
            val p = item.payload
            p.kind == ItemKind.Card && (
                q.isEmpty() ||
                    p.title.contains(q, ignoreCase = true) ||
                    p.bankName.contains(q, ignoreCase = true) ||
                    p.cardHolder.contains(q, ignoreCase = true) ||
                    p.cardNumber.contains(q) ||
                    p.iban.contains(q, ignoreCase = true) ||
                    p.accountNumber.contains(q)
                )
        }.sortedWith(compareByDescending<VaultItem> { it.payload.favorite }.thenByDescending { it.payload.editedAt })
    }
    val selected = items.firstOrNull { it.id == selectedId }?.takeIf { it.payload.kind == ItemKind.Card }

    BackHandler(enabled = selected != null) { selectedId = null }

    if (selected != null) {
        BankCardDetail(
            item = selected,
            onBack = { selectedId = null },
            onEdit = { onEdit(selected.id) },
            onDelete = { onDelete(selected.id); selectedId = null },
            onToast = onToast,
            clipboardClearMillis = clipboardClearMillis,
        )
        return
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    str.tabBankCards,
                    color = c.text, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).statusBarsPadding().padding(top = 12.dp),
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(c.container)
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SIcon(RefugeIcons.Search, c.muted, 20.dp)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text("${str.searchBankCards} (${cards.size.fa()})", color = c.muted, fontSize = 15.sp)
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(color = c.text, fontSize = 15.sp),
                        cursorBrush = SolidColor(c.primary),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            // سطل زباله از همین بخش هم باز می‌شود؛ حذف کارت‌ها به آنجا می‌رود.
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.container)
                    .clickable(role = Role.Button, onClick = onOpenTrash)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(str.trashTitle, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                if (trashedCount > 0) Pill(trashedCount.fa(), c.primaryContainer, c.onPrimaryContainer)
                SIcon(RefugeIcons.ChevronRight, c.muted, 20.dp)
            }
            if (cards.isEmpty()) {
                if (items.none { it.payload.kind == ItemKind.Card }) {
                    Card {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(str.bankCardsEmpty, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Text(str.bankCardsEmptyBody, color = c.muted, fontSize = 13.sp, lineHeight = 20.sp)
                        }
                    }
                } else {
                    Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                        Text("موردی پیدا نشد", color = c.muted, fontSize = 15.sp)
                    }
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(cards, key = { it.id }) { item ->
                        val p = item.payload
                        Card(padding = 14.dp) {
                            Column(
                                Modifier.fillMaxWidth().clickable(role = Role.Button) { selectedId = item.id },
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Box(Modifier.size(40.dp).clip(CircleShape).background(c.container), contentAlignment = Alignment.Center) {
                                        SIcon(RefugeIcons.Card, c.text)
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(p.bankName.ifBlank { p.title }, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                        if (p.cardHolder.isNotBlank()) Text(p.cardHolder, color = c.muted, fontSize = 13.sp, maxLines = 1)
                                    }
                                    if (p.favorite) Text("★", color = c.primary, fontSize = 14.sp)
                                }
                                Text(maskCardNumber(p.cardNumber), color = c.text, fontSize = 16.sp, fontFamily = Mono, textAlign = TextAlign.Left)
                                if (p.cardExpiry.isNotBlank()) Text("انقضا ${p.cardExpiry}", color = c.muted, fontSize = 12.sp, fontFamily = Mono)
                            }
                        }
                    }
                    item { Spacer(Modifier.height(96.dp)) }
                }
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(20.dp)
                .size(60.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(c.primary)
                .clickable(role = Role.Button, onClickLabel = "افزودن کارت", onClick = onAdd),
            contentAlignment = Alignment.Center,
        ) { SIcon(RefugeIcons.Plus, c.onPrimary, 28.dp, "افزودن کارت") }
    }
}

/** ردیف جزئیات کارت با کپی تایمردار و چشم جداگانه برای فیلدهای حساس. */
@Composable
private fun BankCardFieldRow(
    label: String,
    value: String,
    maskedValue: String? = null,
    mono: Boolean = true,
    copyLabel: String,
    copyText: String,
    clipboardClearMillis: Long,
    onToast: (String) -> Unit,
    copyToast: String,
) {
    val c = Refuge.colors
    val ctx = LocalContext.current
    var shown by remember(value) { mutableStateOf(false) }
    val hidden = maskedValue != null
    Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, color = c.muted, fontSize = 12.sp)
            Text(
                if (hidden && !shown) maskedValue!! else value,
                color = c.text, fontSize = 16.sp,
                fontFamily = if (mono) Mono else FontFamily.Default,
                textAlign = if (mono) TextAlign.Left else null,
            )
        }
        if (hidden) {
            IconAction(if (shown) RefugeIcons.EyeOff else RefugeIcons.Eye, if (shown) "پنهان کردن" else "نمایش") { shown = !shown }
        }
        IconAction(RefugeIcons.Copy, copyLabel) {
            copySensitive(ctx, copyLabel, copyText, clipboardClearMillis)
            onToast(copyToast)
        }
    }
}

@Composable
private fun BankCardDetail(
    item: VaultItem,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToast: (String) -> Unit,
    clipboardClearMillis: Long,
) {
    val c = Refuge.colors
    val str = Refuge.strings
    val p = item.payload
    var confirmDelete by remember(item.id) { mutableStateOf(false) }
    val clearNote = "${(clipboardClearMillis / 1000L).toInt().fa()} ثانیهٔ دیگر پاک می‌شود."

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            Modifier.statusBarsPadding().padding(top = 12.dp).height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconAction(RefugeIcons.ChevronRight, "بازگشت", tint = c.text, onClick = onBack)
            Spacer(Modifier.weight(1f))
            IconAction(RefugeIcons.Edit, "ویرایش", tint = c.text, background = c.container, onClick = onEdit)
        }

        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(72.dp).clip(CircleShape).background(c.container), contentAlignment = Alignment.Center) {
                SIcon(RefugeIcons.Card, c.text, 34.dp)
            }
            Text(p.bankName.ifBlank { p.title }, color = c.text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            if (p.cardHolder.isNotBlank()) Text(p.cardHolder, color = c.muted, fontSize = 15.sp)
            if (p.favorite) Text("★ علاقه‌مندی", color = c.primary, fontSize = 13.sp)
        }

        Card(padding = 6.dp) {
            Column {
                if (p.bankName.isNotEmpty()) {
                    BankCardFieldRow("بانک", p.bankName, mono = false, copyLabel = "bank", copyText = p.bankName, clipboardClearMillis = clipboardClearMillis, onToast = onToast, copyToast = "کپی شد")
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                }
                if (p.cardHolder.isNotEmpty()) {
                    BankCardFieldRow("نام دارندهٔ کارت", p.cardHolder, mono = false, copyLabel = "holder", copyText = p.cardHolder, clipboardClearMillis = clipboardClearMillis, onToast = onToast, copyToast = "کپی شد")
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                }
                BankCardFieldRow(
                    "شمارهٔ کارت", formatCardNumber(p.cardNumber), maskedValue = maskCardNumber(p.cardNumber),
                    copyLabel = "card", copyText = p.cardNumber, clipboardClearMillis = clipboardClearMillis, onToast = onToast,
                    copyToast = "شمارهٔ کارت کپی شد. $clearNote",
                )
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                if (p.cardExpiry.isNotEmpty()) {
                    BankCardFieldRow("تاریخ انقضا", p.cardExpiry, copyLabel = "expiry", copyText = p.cardExpiry, clipboardClearMillis = clipboardClearMillis, onToast = onToast, copyToast = "کپی شد")
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                }
                if (p.cardCvv.isNotEmpty()) {
                    BankCardFieldRow(
                        "CVV2", p.cardCvv, maskedValue = "•••",
                        copyLabel = "cvv", copyText = p.cardCvv, clipboardClearMillis = clipboardClearMillis, onToast = onToast,
                        copyToast = "CVV2 کپی شد. $clearNote",
                    )
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                }
                if (p.cardPin.isNotEmpty()) {
                    BankCardFieldRow(
                        "رمز کارت (PIN)", p.cardPin, maskedValue = "••••",
                        copyLabel = "pin", copyText = p.cardPin, clipboardClearMillis = clipboardClearMillis, onToast = onToast,
                        copyToast = "PIN کپی شد",
                    )
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                }
                if (p.iban.isNotEmpty()) {
                    BankCardFieldRow(
                        "شبا", formatIban(p.iban), maskedValue = maskIban(p.iban),
                        copyLabel = "iban", copyText = p.iban, clipboardClearMillis = clipboardClearMillis, onToast = onToast,
                        copyToast = "شبا کپی شد. $clearNote",
                    )
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                }
                if (p.accountNumber.isNotEmpty()) {
                    BankCardFieldRow(
                        "شماره حساب", p.accountNumber, maskedValue = "•••• " + p.accountNumber.takeLast(4),
                        copyLabel = "account", copyText = p.accountNumber, clipboardClearMillis = clipboardClearMillis, onToast = onToast,
                        copyToast = "شماره حساب کپی شد. $clearNote",
                    )
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                }
                if (p.mobileBank.isNotEmpty()) {
                    BankCardFieldRow("اطلاعات همراه‌بانک", p.mobileBank, mono = false, copyLabel = "mobileBank", copyText = p.mobileBank, clipboardClearMillis = clipboardClearMillis, onToast = onToast, copyToast = "کپی شد")
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                }
                if (p.branch.isNotEmpty()) {
                    BankCardFieldRow("شعبه", p.branch, mono = false, copyLabel = "branch", copyText = p.branch, clipboardClearMillis = clipboardClearMillis, onToast = onToast, copyToast = "کپی شد")
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                }
            }
        }

        if (p.note.isNotEmpty()) {
            Card {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("یادداشت", color = c.muted, fontSize = 12.sp)
                    Text(p.note, color = c.text, fontSize = 15.sp, lineHeight = 26.sp)
                }
            }
        }

        // حذف دو مرحله‌ای؛ مثل بقیهٔ ورودی‌ها به سطل زباله می‌رود، نه حذف مستقیم.
        if (confirmDelete) {
            Card(background = c.secondaryContainer) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("این کارت به سطل زباله منتقل شود؟", color = c.onSecondaryContainer, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(24.dp)).background(c.container)
                                .clickable(role = Role.Button) { confirmDelete = false },
                            contentAlignment = Alignment.Center,
                        ) { Text(str.cancel, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
                        Box(
                            Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(24.dp)).background(c.secondary)
                                .clickable(role = Role.Button) { confirmDelete = false; onDelete() },
                            contentAlignment = Alignment.Center,
                        ) { Text(str.deleteToTrash, color = c.bg, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        } else {
            Text(
                str.deleteToTrash,
                color = c.secondary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { confirmDelete = true }.padding(vertical = 14.dp),
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(32.dp))
    }
}
