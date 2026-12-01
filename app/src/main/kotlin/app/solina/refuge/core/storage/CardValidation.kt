package app.solina.refuge.core.storage

import app.solina.refuge.scan.luhnValid
import java.util.Calendar

/**
 * اعتبارسنجی خالص کارت بانکی و شبا — بدون وابستگی اندرویدی، تا با تست واحد قابل بررسی باشد.
 *
 * هیچ‌یک از این تابع‌ها چیزی را ثبت (log) نمی‌کنند و مقدار حساسی برنمی‌گردانند؛
 * فقط درست/نادرست یا رشتهٔ ماسک‌شده می‌دهند.
 */

/** آزمون Luhn برای شمارهٔ کارت ۱۶رقمی (فقط رقم، دقیقاً ۱۶ رقم). */
fun isValidCardNumber16(digits: String): Boolean =
    digits.length == 16 && digits.all { it in '0'..'9' } && luhnValid(digits)

/**
 * شبا را به شکل کانونی «IR + حداکثر ۲۴ رقم» برمی‌گرداند (بدون فاصله)؛ ورودی خالی → "".
 * پیشوند IR و فاصله‌ها خودکار اضافه/حذف می‌شوند؛ فقط رقم‌ها نگه داشته می‌شوند.
 * ساختار شبا «IR + ۲ رقم کنترل + ۲۲ رقم BBAN» است (۲۶ کاراکتر)؛ اگر ورودی با IR
 * شروع شود، ۲۴ رقمِ بعد از آن نگه داشته می‌شود و اگر فقط رقم باشد، تا ۲۴ رقم
 * (کنترل + BBAN) نگه داشته می‌شود تا تایپِ تدریجی، پیشوندِ شبای نهایی بماند.
 */
fun normalizeIban(raw: String): String {
    val compact = raw.filter { !it.isWhitespace() }.uppercase()
    val digits = if (compact.startsWith("IR")) compact.substring(2).filter { it in '0'..'9' }
    else compact.filter { it in '0'..'9' }
    val kept = digits.take(24)
    if (kept.isEmpty()) return ""
    return "IR$kept"
}

/** شبا را برای نمایش به گروه‌های ۴تایی می‌شکند («IR77 8201 …»). */
fun formatIban(raw: String): String {
    val clean = normalizeIban(raw)
    if (clean.isEmpty()) return ""
    return clean.chunked(4).joinToString(" ")
}

/**
 * اعتبارسنجی شبای ایران: با IR شروع شود، ۲۶ کاراکتر باشد، و پس از جابه‌جایی
 * ۴ کاراکتر اول به انتها، باقیماندهٔ mod-97 برابر ۱ شود (ISO 13616).
 * محاسبه بدون BigInteger انجام می‌شود تا روی همهٔ نسخه‌های اندروید کار کند.
 */
fun isValidIranIban(iban: String): Boolean {
    val clean = iban.filter { !it.isWhitespace() }.uppercase()
    if (clean.length != 26 || !clean.startsWith("IR")) return false
    if (!clean.substring(2).all { it in '0'..'9' }) return false
    val rearranged = clean.substring(4) + clean.substring(0, 4)
    var remainder = 0
    for (ch in rearranged) {
        val value = if (ch in '0'..'9') ch - '0' else ch - 'A' + 10
        remainder = if (value < 10) (remainder * 10 + value) % 97 else (remainder * 100 + value) % 97
    }
    return remainder == 1
}

/**
 * آیا «MM/YY» معتبر است و نگذشته (پایان ماه انقضا >= ماه جاری)؟
 * سال/ماه جاری به‌عنوان ورودی گرفته می‌شود تا تست‌پذیر بماند.
 */
fun isValidExpiryNotPast(expiry: String, nowYear: Int, nowMonth: Int): Boolean {
    val m = Regex("""^(0[1-9]|1[0-2])/(\d{2})$""").matchEntire(expiry.trim()) ?: return false
    val month = m.groupValues[1].toInt()
    val year = 2000 + m.groupValues[2].toInt()
    return year > nowYear || (year == nowYear && month >= nowMonth)
}

/** مثل [isValidExpiryNotPast] با ماه جاری دستگاه. */
fun isValidExpiryNotPast(expiry: String): Boolean {
    val cal = Calendar.getInstance()
    return isValidExpiryNotPast(expiry, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
}

/** شمارهٔ کارت را ماسک می‌کند: «•••• 1234» (فقط ۴ رقم آخر). */
fun maskCardNumber(number: String): String {
    val digits = number.filter { it in '0'..'9' }
    return if (digits.length >= 4) "•••• " + digits.takeLast(4) else "••••"
}

/** شبا را ماسک می‌کند: «IR•••• 1234» (فقط ۴ رقم آخر). */
fun maskIban(iban: String): String {
    val clean = normalizeIban(iban)
    return if (clean.length == 26) "IR•••• " + clean.takeLast(4) else "••••"
}
