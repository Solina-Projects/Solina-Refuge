package app.solina.refuge.ui.i18n

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * برچسب‌های کوتاه تب‌ها باید همیشه کوتاه‌تر از برچسب کامل باشند؛
 * وگرنه ۶ تب در نوار پایین گوشی‌های باریک (۳۶۰dp) جا نمی‌شوند
 * و تب تنظیمات (چپ‌ترین در RTL) بیرون می‌افتد.
 */
class AppStringsTest {
    @Test
    fun shortTabLabelsAreShorterThanFullLabelsInBothLocales() {
        for (strings in listOf(PersianStrings, EnglishStrings)) {
            assertTrue(strings.tabBankCardsShort.isNotBlank())
            assertTrue(strings.tabNotesTasksShort.isNotBlank())
            assertTrue(strings.tabBankCardsShort.length < strings.tabBankCards.length)
            assertTrue(strings.tabNotesTasksShort.length < strings.tabNotesTasks.length)
        }
    }
}
