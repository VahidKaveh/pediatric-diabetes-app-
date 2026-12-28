package ir.ckar.diabetesapp.ui.screens

import androidx.compose.runtime.Composable
import ir.ckar.diabetesapp.R
import ir.ckar.diabetesapp.ui.components.InfoCard
import ir.ckar.diabetesapp.ui.components.Page
import ir.ckar.diabetesapp.ui.components.ScreenTitle
import ir.ckar.diabetesapp.ui.components.SecondaryButton
import ir.ckar.diabetesapp.ui.components.Tone

/** Concise, jargon-free quick guide for the mother (daily caregiver). */
@Composable
fun MotherGuideScreen(onBack: () -> Unit) {
    Page(
        bottomBar = {
            SecondaryButton("برگرد", iconRes = R.drawable.ic_back) { onBack() }
        },
    ) {
        ScreenTitle("راهنمای سریع مادر", "هر بار فقط یک قدم انجام بده.")
        InfoCard(
            "کارت آبی بالای صفحه خانه نشان می‌دهد الان چه کاری لازم است. " +
                "بعد از انجام هر کار، آن کارت عوض می‌شود.",
            Tone.ACCENT, titleFa = "قدم بعدی", alwaysExpanded = true,
        )
        InfoCard(
            "۱. اول غذا یا میان‌وعده را انتخاب کن.\n" +
                "۲. اگر لازم بود، قند تازه را بگیر و وارد کن.\n" +
                "۳. بعد از تزریق، حتماً دکمه «زدم» را بزن.",
            Tone.PLAIN, titleFa = "غذا و انسولین", alwaysExpanded = true,
        )
        InfoCard(
            "اگر غذا یا تست قند را چند دقیقه پیش انجام داده‌ای، " +
                "دکمه «ساعت دیگر» را بزن و ساعت واقعی را انتخاب کن.",
            Tone.PLAIN, titleFa = "اگر دیرتر ثبت می‌کنی", alwaysExpanded = true,
        )
        InfoCard(
            "اگر لرزش، عرق یا بی‌حالی دیدی، دکمه «نشانه افت دارد» را بزن " +
                "و قدم‌به‌قدم جلو برو. همیشه آب‌میوه کوچک دم دست باشد.",
            Tone.WARN, titleFa = "افت قند", alwaysExpanded = true,
        )
        InfoCard(
            "اگر پیام تازه از خانواده روی خانه دیدی، بعد از خواندن دکمه «دیدم» را بزن.",
            Tone.GOOD, titleFa = "پیام خانواده", alwaysExpanded = true,
        )
    }
}

/** Concise operational checklist for the Manager (behind PIN). */
@Composable
fun ManagerGuideScreen(onBack: () -> Unit) {
    Page(
        bottomBar = {
            SecondaryButton("برگرد", iconRes = R.drawable.ic_back) { onBack() }
        },
    ) {
        ScreenTitle("راهنمای مدیر", "مراحل راه‌اندازی، ایمنی و بررسی دوره‌ای.")
        InfoCard(
            "۱. در «دستور فعلی پزشک»، ضریب، مرز اصلاحی، مقدار و ساعت انسولین پایه را طبق نسخه پزشک وارد کن.\n" +
                "۲. در «کارت اضطراری»، نام و تلفن پزشک، خانواده و بیمارستان را ثبت کن.",
            Tone.ACCENT, titleFa = "۱. تنظیم دستور پزشک و تماس", alwaysExpanded = true,
        )
        InfoCard(
            "۱. در «زمان‌های آلارم و خواب»، ساعت ناشتا، وعده‌ها، خواب و چک شب را تنظیم کن.\n" +
                "۲. قفل دستی ساعت انسولین پایه به‌طور پیش‌فرض روشن است تا یادگیری روتین ساعت پایه را جابه‌جا نکند.\n" +
                "۳. در «آلارم‌ها و اجازه‌ها»، اعلان، آلارم دقیق و بی‌محدودیت باتری را روشن کن.",
            Tone.PLAIN, titleFa = "۲. آلارم‌ها و یادگیری روتین", alwaysExpanded = true,
        )
        InfoCard(
            "۱. در «جفت‌سازی و همگام‌سازی»، آدرس سرور HTTPS و کد یک‌بارمصرف را وارد کن.\n" +
                "۲. در «پیام خانواده»، نقش این گوشی (مادر/پدر/کودک) را مشخص کن تا پیام‌های هدفمند درست تحویل شوند.",
            Tone.PLAIN, titleFa = "۳. گوشی دوم و پیام خانواده", alwaysExpanded = true,
        )
        InfoCard(
            "• قبل از هر تغییر مهم یا ارتقای نسخه، از «پشتیبان و بازیابی» یک نسخه ذخیره بگیر.\n" +
                "• برنامه هیچ تغییر درمانی را خودکار اعمال نمی‌کند؛ پیشنهادها همیشه نیاز به تأیید مدیر و مشورت با پزشک دارند.",
            Tone.WARN, titleFa = "۴. پشتیبان و ایمنی", alwaysExpanded = true,
        )
    }
}
