package com.neo.novastream.ui

/**
 * Runtime Arabic UI dictionary (audit subset D: full Settings /
 * notifications / toasts / player descriptions). Exact phrases
 * live in [MAP]; interpolated strings (counts, versions, sizes,
 * health/backup/sync summaries) are handled by the template
 * rules in [template], so a concatenated English string passed
 * through [t] at its display point still localizes whole.
 * Arabic plurals follow CLDR categories (zero/one/two/few
 * 3-10/many 11-99/other); counts render in Arabic-Indic digits,
 * technical units (MB/GB/Hz/sp) stay Latin to avoid bidi noise.
 */
object L10n {
    @Volatile var arabic: Boolean = java.util.Locale.getDefault().language == "ar"
        set(value) {
            field = value
            synchronized(cache) { cache.clear() }
        }

    /** In-app language wins over system (audit #39):
     *  blank appLanguage = follow system. Pure, tested. */
    fun isArabicFor(
        appLanguage: String,
        systemLanguage: String,
    ): Boolean = appLanguage.ifBlank { systemLanguage }
        .startsWith("ar", ignoreCase = true)

    /** Seed from the stored in-app language before any
     *  background notification is built. Process start
     *  (recording alarm/boot) otherwise only knows the
     *  system locale, so Arabic-app users on an English
     *  system got English notifications with un-isolated
     *  Arabic titles. Theme composition re-seeds the same
     *  value when the UI opens. */
    fun seedFromAppLanguage(appLanguage: String) {
        arabic = isArabicFor(
            appLanguage,
            java.util.Locale.getDefault().language,
        )
    }

    /** Every exact key, for the missing-key guard test. */
    val keys: Set<String> get() = MAP.keys

    // t() runs inside composition; cache template results
    // (bounded, eldest evicted) so regexes run once per string.
    private val cache = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, String>?,
        ): Boolean = size > 512
    }

    fun t(text: String): String {
        if (!arabic || text.isEmpty()) return text
        MAP[text]?.let { return it }
        synchronized(cache) { cache[text]?.let { return it } }
        val out = template(text) ?: text
        synchronized(cache) { cache[text] = out }
        return out
    }

    /** True when [text] has an exact or template translation. */
    fun hasTranslation(text: String): Boolean =
        text in MAP || template(text) != null

    /** Bidi-isolate embedded user content (titles/names) in Arabic frames. */
    fun isolate(text: String): String =
        if (arabic && text.isNotEmpty()) "\u2066$text\u2069" else text

    fun locale(): java.util.Locale =
        if (arabic) java.util.Locale.forLanguageTag("ar-EG")
        else java.util.Locale.getDefault()

    /** ASCII digits -> Arabic-Indic (٠١٢٣٤٥٦٧٨٩) in Arabic mode. */
    fun digits(value: Any): String {
        val s = value.toString()
        if (!arabic) return s
        return buildString(s.length) {
            for (c in s) append(if (c in '0'..'9') '٠' + (c - '0') else c)
        }
    }

    fun number(value: Long): String =
        java.text.NumberFormat.getIntegerInstance(locale()).format(value)

    fun date(epochMs: Long): String =
        java.text.SimpleDateFormat("d MMM yyyy", locale())
            .format(java.util.Date(epochMs))

    fun dateTime(epochMs: Long): String =
        java.text.SimpleDateFormat("d MMM yyyy HH:mm", locale())
            .format(java.util.Date(epochMs))

    fun time(epochMs: Long): String =
        java.text.SimpleDateFormat("HH:mm", locale())
            .format(java.util.Date(epochMs))

    /** Forward chevron glyph, mirrored in RTL. */
    fun chevron(rtl: Boolean = arabic): String = if (rtl) "‹" else "›"

    /** Back chevron glyph, mirrored in RTL. */
    fun backChevron(rtl: Boolean = arabic): String = if (rtl) "›" else "‹"

    /** CLDR Arabic plural pick; English falls back to one/other. */
    fun plural(
        count: Int,
        zero: String, one: String, two: String,
        few: String, many: String, other: String,
        enOne: String, enOther: String,
    ): String = if (!arabic) {
        if (count == 1) enOne else enOther
    } else when {
        count == 0 -> zero
        count == 1 -> one
        count == 2 -> two
        count % 100 in 3..10 -> few
        count % 100 in 11..99 -> many
        else -> other
    }

    private fun counted(
        count: Int, en: String,
        zero: String, one: String, two: String,
        few: String, many: String, other: String,
        enPlural: String = "${en}s",
    ): String = plural(
        count, zero, one, two,
        "${digits(count)} $few", "${digits(count)} $many",
        "${digits(count)} $other",
        "1 $en", "$count $enPlural",
    )

    fun downloads(count: Int): String = counted(
        count, "download", "لا تنزيلات", "تنزيل واحد", "تنزيلان",
        "تنزيلات", "تنزيلًا", "تنزيل",
    )

    fun episodes(count: Int): String = counted(
        count, "episode", "لا حلقات", "حلقة واحدة", "حلقتان",
        "حلقات", "حلقةً", "حلقة",
    )

    fun minutes(count: Int): String = counted(
        count, "minute", "لا دقائق", "دقيقة واحدة", "دقيقتان",
        "دقائق", "دقيقةً", "دقيقة",
    )

    fun seconds(count: Int): String = counted(
        count, "second", "لا ثوانٍ", "ثانية واحدة", "ثانيتان",
        "ثوانٍ", "ثانيةً", "ثانية",
    )

    fun profiles(count: Int): String = counted(
        count, "profile", "لا ملفات", "ملف واحد", "ملفان",
        "ملفات", "ملفًا", "ملف",
    )

    fun channels(count: Int): String = counted(
        count, "channel", "لا قنوات", "قناة واحدة", "قناتان",
        "قنوات", "قناةً", "قناة",
    )

    fun copies(count: Int): String = counted(
        count, "copy", "لا نسخ", "نسخة واحدة", "نسختان",
        "نسخ", "نسخةً", "نسخة", enPlural = "copies",
    )

    /** "1h 5m" / "٤٥ دقيقة" style duration for descriptions. */
    fun durationText(totalSecs: Long): String {
        if (totalSecs <= 0) return ""
        val h = (totalSecs / 3600).toInt()
        val m = ((totalSecs % 3600) / 60).toInt()
        val s = (totalSecs % 60).toInt()
        if (!arabic) return when {
            h > 0 -> "${h}h ${m}m"
            m > 0 -> "${m}m"
            else -> "${s}s"
        }
        val hours = when {
            h == 0 -> ""
            h == 1 -> "ساعة واحدة"
            h == 2 -> "ساعتان"
            h % 100 in 3..10 -> "${digits(h)} ساعات"
            else -> "${digits(h)} ساعة"
        }
        val mins = if (m == 0) "" else minutes(m)
        val secs = if (h == 0 && m == 0) seconds(s) else ""
        return listOf(hours, mins, secs)
            .filter { it.isNotBlank() }.joinToString(" و")
    }

    /** TalkBack label/state for the player seek bar. */
    fun seekLabel(): String = t("Seek bar")

    fun seekState(positionMs: Long, durationMs: Long): String {
        val pos = durationText(positionMs / 1000)
            .ifBlank { if (arabic) "البداية" else "start" }
        if (durationMs <= 0) return pos
        val total = durationText(durationMs / 1000)
        val pct = (positionMs * 100 / durationMs).coerceIn(0, 100)
        return if (arabic) {
            "$pos من $total، ${digits(pct)}٪"
        } else {
            "$pos of $total, $pct percent"
        }
    }

    fun languageName(code: String): String = when (code.lowercase()) {
        "" -> t("Auto")
        "en" -> if (arabic) "الإنجليزية" else "English"
        "ar" -> if (arabic) "العربية" else "Arabic"
        "fr" -> if (arabic) "الفرنسية" else "French"
        "es" -> if (arabic) "الإسبانية" else "Spanish"
        "de" -> if (arabic) "الألمانية" else "German"
        "tr" -> if (arabic) "التركية" else "Turkish"
        "hi" -> if (arabic) "الهندية" else "Hindi"
        "ur" -> if (arabic) "الأردية" else "Urdu"
        else -> code.uppercase()
    }
    private val MAP: Map<String,String> = mapOf(
        // Integration K: Stalker/multi-view/recording/
        // WT share-paste/download-subtitle strings.
        "Add MAG portal" to "إضافة بوابة MAG",
        "Add channel" to "إضافة قناة",
        "Change channel" to "تغيير القناة",
        "Close channel" to "إغلاق القناة",
        "Delete recording" to "حذف التسجيل",
        "MAC address" to "عنوان MAC",
        "MAG Portal" to "بوابة MAG",
        "Multi-view" to "العرض المتعدد",
        "Portal address" to "عنوان البوابة",
        "Profile name" to "اسم الملف",
        "Recordings" to "التسجيلات",
        "Scheduled" to "مجدول",
        "Search channels" to "ابحث في القنوات",
        "Search…" to "ابحث…",
        "Filter categories…" to "تصفية الفئات…",
        "Loading your catalog…" to "جارٍ تحميل الكتالوج…",
        "Recording cancelled" to "تم إلغاء التسجيل",
        "Recording scheduled" to "تمت جدولة التسجيل",
        "Reminder removed" to "تمت إزالة التذكير",
        "Error details copied (no credentials)" to "تم نسخ تفاصيل الخطأ (بدون بيانات الدخول)",
        "MAG portal added" to "تمت إضافة بوابة MAG",
        "Already downloaded or can't be downloaded" to "تم تنزيله بالفعل أو لا يمكن تنزيله",
        "Nothing to clean up" to "لا شيء لتنظيفه",
        "Couldn't resume — title not in your catalog" to "تعذّر الاستئناف — العنوان غير موجود في الكتالوج",
        "Room created — invite copied" to "تم إنشاء الغرفة — تم نسخ الدعوة",
        "Search programmes" to "ابحث في البرامج",
        "Stop recording" to "إيقاف التسجيل",
        "Swap with focused" to "التبديل مع المركّزة",
        "This channel could not be loaded." to "تعذّر تحميل هذه القناة.",
        "free" to "متاح",
        "recorded" to "تم تسجيله",
        "Share room code" to "مشاركة رمز الغرفة",
        "Paste code" to "لصق الرمز",
        "Retry subtitles" to "إعادة محاولة الترجمة",
        "Searching subtitles…" to "جارٍ البحث عن الترجمة…",
        "Subtitles added" to "تمت إضافة الترجمة",
        "No subtitles found" to "لم يتم العثور على ترجمة",
        "Home" to "الرئيسية",
        "Featured" to "مميز",
        "Live" to "مباشر",
        "Live TV" to "البث المباشر",
        "Waiting" to "في الانتظار",
        "Waiting…" to "في الانتظار…",
        "File missing" to "الملف مفقود",
        "File missing — delete to remove" to "الملف مفقود — احذفه للإزالة",
        "Downloaded" to "تم التنزيل",
        "Downloaded — tap to play offline" to "تم التنزيل — اضغط للتشغيل دون اتصال",
        "Failed" to "فشل",
        "Failed — tap Retry to resume" to "فشل — اضغط إعادة المحاولة للاستئناف",
        "Unknown status" to "حالة غير معروفة",
        "4-digit PIN" to "رمز PIN من ٤ أرقام",
        "Movies" to "أفلام",
        "Series" to "مسلسلات",
        "Search" to "بحث",
        "Settings" to "الإعدادات",
        "Downloads" to "التنزيلات",
        "My List" to "قائمتي",
        "Play" to "تشغيل",
        "Pause" to "إيقاف مؤقت",
        "Resume" to "استئناف",
        "Cancel" to "إلغاء",
        "Delete" to "حذف",
        "Close" to "إغلاق",
        "Back" to "رجوع",
        "Done" to "تم",
        "Retry" to "إعادة المحاولة",
        "Later" to "لاحقًا",
        "Today" to "اليوم",
        "Yesterday" to "أمس",
        "Refresh now" to "تحديث الآن",
        "Refresh" to "تحديث",
        "Clear" to "مسح",
        "All" to "الكل",
        "Details" to "التفاصيل",
        "Trailer" to "المقطع الدعائي",
        "Favorite" to "المفضلة",
        "Download" to "تنزيل",
        "Together" to "معًا",
        "More" to "المزيد",
        "Cast" to "طاقم العمل",
        "Director" to "المخرج",
        "Franchise" to "السلسلة",
        "More Like This" to "أعمال مشابهة",
        "Continue watching" to "متابعة المشاهدة",
        "Continue Watching" to "متابعة المشاهدة",
        "Recommended for you" to "مقترح لك",
        "Recently Added" to "أضيف حديثًا",
        "Top Rated" to "الأعلى تقييمًا",
        "Top 10 today" to "أفضل ١٠ اليوم",
        "Recently watched" to "شوهد مؤخرًا",
        "Live Now" to "مباشر الآن",
        "Surprise Me" to "فاجئني",
        "TV Guide" to "دليل القنوات",
        "Groups" to "المجموعات",
        "New since your last visit" to "جديد منذ زيارتك الأخيرة",
        "Customize Home" to "تخصيص الرئيسية",
        "Filters" to "الفلاتر",
        "Sort" to "الترتيب",
        "Type" to "النوع",
        "Best match" to "الأفضل تطابقًا",
        "Newest" to "الأحدث",
        "Top rated" to "الأعلى تقييمًا",
        "Sort by" to "ترتيب حسب",
        "Recent" to "الأحدث",
        "Arabic" to "العربية",
        "Egyptian & Arabic" to "مصري وعربي",
        "Trending now" to "الرائج الآن",
        "Trending titles" to "عناوين رائجة",
        "Find anything, instantly" to "ابحث عن أي شيء فورًا",
        "Titles, channels, actors…" to "عناوين، قنوات، ممثلون…",
        "Clear search" to "مسح البحث",
        "Voice search" to "البحث الصوتي",
        "No matches on this server" to "لا توجد نتائج على هذا الخادم",
        "Try another title, actor or genre" to "جرّب عنوانًا أو ممثلًا أو نوعًا آخر",
        "Closest matches" to "أقرب النتائج",
        "Best matches" to "أفضل النتائج",
        "Year & rating" to "السنة والتقييم",
        "Search filters" to "فلاتر البحث",
        "Apply" to "تطبيق",
        "Any rating" to "أي تقييم",
        "Minimum rating" to "الحد الأدنى للتقييم",
        "Any year" to "أي سنة",
        "Genre" to "النوع",
        "Quality" to "الجودة",
        "Language" to "اللغة",
        "Playback" to "التشغيل",
        "Appearance" to "المظهر",
        "Data & backup" to "البيانات والنسخ الاحتياطي",
        "Security & kids" to "الأمان والأطفال",
        "Profiles" to "الملفات الشخصية",
        "Add viewer" to "إضافة مشاهد",
        "Switch viewer" to "تبديل المشاهد",
        "Switch server" to "تبديل الخادم",
        "Add profile" to "إضافة ملف",
        "Edit profile" to "تعديل الملف",
        "Delete profile" to "حذف الملف",
        "Your server login" to "بيانات خادمك",
        "Xtream Codes" to "Xtream Codes",
        "M3U playlist" to "قائمة M3U",
        "Scan QR" to "مسح QR",
        "Import M3U file" to "استيراد ملف M3U",
        "Apply link" to "تطبيق الرابط",
        "Username" to "اسم المستخدم",
        "Password" to "كلمة المرور",
        "Server" to "الخادم",
        "Backup server" to "خادم احتياطي",
        "Name" to "الاسم",
        "Edit" to "تعديل",
        "Current" to "الحالي",
        "Avatar" to "الصورة",
        "Maturity" to "الفئة العمرية",
        "Delete viewer" to "حذف المشاهد",
        "Catalog update available" to "يتوفر تحديث للكتالوج",
        "Refresh to see the newest titles." to "حدّث لرؤية أحدث العناوين.",
        "Updating catalog…" to "جارٍ تحديث الكتالوج…",
        "Loading your catalog" to "جارٍ تحميل الكتالوج",
        "Account" to "الحساب",
        "account" to "حساب",
        "Show account details" to "إظهار تفاصيل الحساب",
        "Hide account details" to "إخفاء تفاصيل الحساب",
        "1 day left" to "تبقّى يوم واحد",
        "Active" to "نشط",
        "Expired" to "منتهي",
        "Expires" to "ينتهي",
        "Connections" to "الاتصالات",
        "Status" to "الحالة",
        "Watch Together" to "المشاهدة معًا",
        "Join a room" to "الانضمام إلى غرفة",
        "Join room" to "انضم إلى الغرفة",
        "Join with code" to "الانضمام برمز",
        "New code" to "رمز جديد",
        "Leave room" to "مغادرة الغرفة",
        "Send" to "إرسال",
        "Members" to "الأعضاء",
        "Room code" to "رمز الغرفة",
        "Pairing code" to "رمز الاقتران",
        "Streamora Sync" to "مزامنة Streamora",
        "Sync now" to "زامن الآن",
        "This phone" to "هذا الهاتف",
        "Guest" to "ضيف",
        "Host" to "المضيف",
        "Subtitles" to "الترجمة",
        "Audio track" to "المسار الصوتي",
        "Playback speed" to "سرعة التشغيل",
        "Aspect ratio" to "نسبة العرض",
        "More options" to "خيارات إضافية",
        "Off" to "إيقاف",
        "Auto" to "تلقائي",
        "Auto (Arabic)" to "تلقائي (العربية)",
        "Search subtitles" to "بحث عن ترجمة",
        "Search subtitles online" to "بحث عن ترجمة عبر الإنترنت",
        "Subtitle loaded" to "تم تحميل الترجمة",
        "Subtitle applied" to "تم تطبيق الترجمة",
        "Online subtitle" to "ترجمة عبر الإنترنت",
        "Subtitle file" to "ملف ترجمة",
        "Buffering" to "جارٍ التخزين المؤقت",
        "Playing" to "جارٍ التشغيل",
        "Paused" to "متوقف مؤقتًا",
        "Stopped" to "متوقف",
        "Volume" to "مستوى الصوت",
        "Brightness" to "السطوع",
        "Skip Intro" to "تخطي المقدمة",
        "Next episode" to "الحلقة التالية",
        "Previous episode" to "الحلقة السابقة",
        "Channel list" to "قائمة القنوات",
        "Cast to TV" to "البث إلى التلفاز",
        "Tap to play · direct, no search needed" to "اضغط للتشغيل · مباشرة، بدون بحث",
        "REMEMBERED" to "محفوظ",
        "Forget" to "نسيان",
        "2.4GHz or 5GHz — either way works" to "2.4GHz أو 5GHz — يعمل في الحالتين",
        "Phone and TV can be on different bands." to "يمكن أن يكون الهاتف والتلفاز على نطاقين مختلفين.",
        "Searching for TVs…" to "جارٍ البحث عن التلفزيونات…",
        "Remembered TV stays above, even if search finds nothing." to "يبقى التلفاز المحفوظ في الأعلى حتى لو لم يجد البحث شيئًا.",
        "Make sure the TV is on." to "تأكد من تشغيل التلفاز.",
        "Search again" to "ابحث مرة أخرى",
        "+ Add TV by address" to "+ إضافة تلفاز بالعنوان",
        "Use \u201cAdd TV by address\u201d when search can't see your TV — different band, guest Wi-Fi, or a separate network." to "استخدم «إضافة تلفاز بالعنوان» عندما لا يرى البحث تلفازك — نطاق مختلف أو شبكة ضيوف أو شبكة منفصلة.",
        "Add TV by address" to "إضافة تلفاز بالعنوان",
        "TV address" to "عنوان التلفاز",
        "Example: 192.168.1.50" to "مثال: 192.168.1.50",
        "Find it on the TV: Settings > Network > IP address. Type it once — Streamora remembers it." to "اعثر عليه في التلفاز: الإعدادات > الشبكة > عنوان IP. اكتبه مرة واحدة — وسيحفظه Streamora.",
        "Check connection" to "فحص الاتصال",
        "That doesn't look like a TV address. Example: 192.168.1.50" to "هذا لا يبدو عنوان تلفاز. مثال: 192.168.1.50",
        "Connection check" to "فحص الاتصال",
        "PLAIN RESULT" to "نتيجة واضحة",
        "Found your TV" to "تم العثور على تلفازك",
        "Can't find your TV" to "لا يمكن العثور على تلفازك",
        "Address answered — TV is reachable." to "أجاب العنوان — يمكن الوصول إلى التلفاز.",
        "That address did not answer." to "لم يجب هذا العنوان.",
        "TV accepts commands" to "التلفاز يقبل الأوامر",
        "TV can't accept commands" to "التلفاز لا يقبل الأوامر",
        "Play / pause / stop can reach the TV." to "أوامر التشغيل / الإيقاف المؤقت / الإيقاف تصل إلى التلفاز.",
        "Commands can't reach the TV." to "الأوامر لا تصل إلى التلفاز.",
        "TV can fetch video from phone" to "التلفاز يستطيع جلب الفيديو من الهاتف",
        "TV can't fetch video from phone" to "التلفاز لا يستطيع جلب الفيديو من الهاتف",
        "Video can come back from the phone." to "يمكن أن يعود الفيديو من الهاتف.",
        "Commands work, but video can't come back." to "الأوامر تعمل، لكن الفيديو لا يمكن أن يعود.",
        "Can't find your TV at that address. Check the address on the TV and that the TV is on." to "لا يمكن العثور على تلفازك عند هذا العنوان. تحقق من العنوان في التلفاز ومن تشغيله.",
        "Found your TV, but commands can't reach it. Your router may be blocking devices from talking to each other." to "تم العثور على تلفازك، لكن الأوامر لا تصل إليه. قد يمنع الراوتر الأجهزة من التحدث مع بعضها.",
        "Your router may separate 2.4GHz and 5GHz, or AP / client isolation is on. Turn isolation off and allow both bands to talk to each other, then check again. Streamora can't override router isolation." to "قد يفصل الراوتر بين 2.4GHz و5GHz، أو أن عزل AP / العملاء مفعّل. أوقف العزل واسمح للنطاقين بالتحدث مع بعضهما، ثم افحص مرة أخرى. لا يستطيع Streamora تجاوز عزل الراوتر.",
        "All good — ready to cast." to "كل شيء جيد — جاهز للبث.",
        "Forget this TV?" to "نسيان هذا التلفاز؟",
        "will be removed. Next time, Streamora searches for it again." to "سيتم حذفه. في المرة القادمة، سيبحث عنه Streamora مرة أخرى.",
        "Forget TV" to "نسيان التلفاز",
        "Keep TV" to "الاحتفاظ بالتلفاز",
        "Background audio" to "الصوت في الخلفية",
        "Sleep timer" to "مؤقت النوم",
        "Stream info" to "معلومات البث",
        "Screenshot" to "لقطة شاشة",
        "Share" to "مشاركة",
        "Export" to "تصدير",
        "Import" to "استيراد",
        "Reset" to "إعادة تعيين",
        "Undo" to "تراجع",
        "Remove" to "إزالة",
        "Selected" to "محدد",
        "Watched" to "تمت مشاهدته",
        "Unwatched only" to "غير المشاهد فقط",
        "Any" to "أي",
        "Seasons" to "المواسم",
        "Episodes" to "الحلقات",
        "Season" to "الموسم",
        "Episode" to "الحلقة",
        "Download episode" to "تنزيل الحلقة",
        "Play episode" to "تشغيل الحلقة",
        "No episodes found for this season." to "لا توجد حلقات لهذا الموسم.",
        "Episodes not available yet" to "الحلقات غير متاحة بعد",
        "Your server grouped the movies here, so they aren't shown as episodes. Real episodes aren't available from this copy yet." to "خادمك جمع الأفلام هنا، لذلك لا تظهر كحلقات. الحلقات الحقيقية غير متاحة من هذه النسخة بعد.",
        "Real episodes aren't available from your server for this title yet." to "الحلقات الحقيقية غير متاحة من خادمك لهذا العنوان بعد.",
        "No description available for this title." to "لا يوجد وصف لهذا العنوان.",
        "Facts" to "حقائق",
        "Now & next" to "الآن والتالي",
        "ON NOW" to "يُعرض الآن",
        "Remind me 5 minutes before" to "ذكّرني قبل ٥ دقائق",
        "Add to group" to "إضافة إلى مجموعة",
        "Mark watched" to "تحديد كمشاهد",
        "More actions" to "إجراءات إضافية",
        "Movie downloads" to "تنزيلات الأفلام",
        "Series downloads" to "تنزيلات المسلسلات",
        "Download started" to "بدأ التنزيل",
        "Resume download" to "استئناف التنزيل",
        "Stop all" to "إيقاف الكل",
        "Stop download" to "إيقاف التنزيل",
        "Delete download" to "حذف التنزيل",
        "Share download" to "مشاركة التنزيل",
        "Storage" to "التخزين",
        "Clean up" to "تنظيف",
        "Delete all" to "حذف الكل",
        "App folder" to "مجلد التطبيق",
        "Chosen folder" to "المجلد المختار",
        "Wi-Fi-only downloads" to "التنزيل عبر Wi-Fi فقط",
        "Speed limit" to "حد السرعة",
        "Unlimited" to "غير محدود",
        "Download folder" to "مجلد التنزيل",
        "Export diagnostics for support" to "تصدير التشخيصات للدعم",
        "Diagnostics" to "التشخيصات",
        "Encrypted backup" to "نسخة احتياطية مشفرة",
        "Open-source licenses" to "تراخيص المصادر المفتوحة",
        "Library" to "المكتبة",
        "Update available" to "يتوفر تحديث",
        "Update now" to "حدّث الآن",
        "A new Streamora is ready" to "إصدار جديد من Streamora جاهز",
        "Bug fixes and improvements." to "إصلاحات وتحسينات.",
        "Downloading update…" to "جارٍ تنزيل التحديث…",
        "Turn off" to "إيقاف",
        "Unlock" to "فتح القفل",
        "Change PIN" to "تغيير الرقم السري",
        "Set app lock PIN" to "تعيين رقم قفل التطبيق",
        "Enter parental PIN" to "أدخل رقم الرقابة الأبوية",
        "Parental control" to "الرقابة الأبوية",
        "Kids mode" to "وضع الأطفال",
        "High contrast" to "تباين عالٍ",
        "Reduce motion" to "تقليل الحركة",
        "Design" to "التصميم",
        "Motion & access" to "الحركة وإمكانية الوصول",
        "Colors" to "الألوان",
        "Theme" to "السمة",
        "System" to "النظام",
        "Dark" to "داكن",
        "Light" to "فاتح",
        "Accent highlights" to "تمييز اللون",
        "Data saver" to "توفير البيانات",
        "Font size" to "حجم الخط",
        "Grid columns" to "أعمدة الشبكة",
        "Start section" to "قسم البدء",
        "Preferred audio" to "الصوت المفضل",
        "Preferred subtitles" to "الترجمة المفضلة",
        "Arabic subtitles on Samsung TV" to "الترجمة العربية على تلفاز Samsung",
        "Send Arabic subtitles when casting (DLNA)" to "إرسال الترجمة العربية عند البث (DLNA)",
        "TV" to "التلفاز",
        "TV & sharing" to "التلفاز والمشاركة",
        "Catalog" to "الكتالوج",
        "Refresh catalog" to "تحديث الكتالوج",
        "Good morning" to "صباح الخير",
        "Good afternoon" to "مساء الخير",
        "Good evening" to "مساء الخير",
        "Good night" to "تصبح على خير",
        "Auto-refresh" to "التحديث التلقائي",
        "Manual only" to "يدوي فقط",
        "Daily" to "يوميًا",
        "Weekly" to "أسبوعيًا",
        "Every 12 hours" to "كل ١٢ ساعة",
        "Every 3 days" to "كل ٣ أيام",
        "Buffer profile" to "ملف التخزين المؤقت",
        "Stream format" to "صيغة البث",
        "User agent" to "وكيل المستخدم",
        "Custom user agent" to "وكيل مستخدم مخصص",
        "Stats overlay" to "طبقة الإحصائيات",
        "Equalizer" to "المعادل",
        "Dialogue boost" to "تعزيز الحوار",
        "Bold" to "عريض",
        "Outline" to "حدود",
        "Background" to "الخلفية",
        "Size" to "الحجم",
        "Color" to "اللون",
        "Delay" to "التأخير",
        "White" to "أبيض",
        "Yellow" to "أصفر",
        "Cyan" to "سماوي",
        "Green" to "أخضر",
        "Pink" to "وردي",
        "Error" to "خطأ",
        "Unknown" to "غير معروف",
        "Server unreachable" to "تعذر الوصول إلى الخادم",
        "Try again" to "حاول مجددًا",
        "No official trailer found" to "لم يتم العثور على مقطع رسمي",
        "Wrong trailer? Next result" to "مقطع خاطئ؟ النتيجة التالية",
        "Watch offline" to "المشاهدة دون اتصال",
        "Watch live" to "مشاهدة مباشرة",
        "Watch from the beginning" to "المشاهدة من البداية",
        "Catch-up" to "الإعادة",
        "Start Over" to "البدء من جديد",
        "Go Live" to "الانتقال للمباشر",
        "Auto-delete watched downloads" to "حذف التنزيلات المشاهدة تلقائيًا",
        "Download subtitles" to "ترجمة التنزيلات",
        "Say a title…" to "قل اسم عنوان…",
        "Storage limit" to "حد التخزين",
        "Your cinema, instantly" to "سينماك، فورًا",
        "Year (optional)" to "السنة (اختياري)",
        "Use PIN" to "استخدام الرقم السري",
        "Remove from Continue Watching" to "إزالة من متابعة المشاهدة",
        "Paste account link or QR text" to "الصق رابط الحساب أو نص QR",
        "Passphrases do not match yet." to "عبارتا المرور غير متطابقتين بعد.",
        "Passphrase (8+ characters)" to "عبارة المرور (٨ أحرف أو أكثر)",
        "Opening…" to "جارٍ الفتح…",
        "No groups yet. Create one below." to "لا توجد مجموعات بعد. أنشئ واحدة بالأسفل.",
        "New group name" to "اسم المجموعة الجديدة",
        "M3U playlist URL or imported file" to "رابط قائمة M3U أو ملف مستورد",
        "Catalog not loaded yet." to "لم يتم تحميل الكتالوج بعد.",
        "Backup server (optional, auto-failover)" to "خادم احتياطي (اختياري، تبديل تلقائي)",
        "Audio delay / lip-sync" to "تأخير الصوت / مزامنة الشفاه",
        "Skip" to "تخطي",
        "Layout" to "التخطيط",
        "Create room as host" to "إنشاء غرفة كمضيف",
        "Server (http://host:port)" to "الخادم (http://host:port)",
        "Spotlight" to "تسليط الضوء",
        "People" to "الأشخاص",
        "Preview" to "معاينة",
        "Delete a download after you finish watching it" to "حذف التنزيل بعد الانتهاء من مشاهدته",
        "Because you watched" to "لأنك شاهدت",
        "Because you liked" to "لأنك أعجبت بـ",
        "More from" to "المزيد من",
        "Directed by" to "إخراج",
        "Continue the franchise" to "أكمل السلسلة",
        "Download pack" to "حزمة تنزيل",
        "Next 3 episodes" to "الحلقات الثلاث التالية",
        "Next 5 episodes" to "الحلقات الخمس التالية",
        "Rest of season" to "بقية الموسم",
        "Unwatched episodes" to "الحلقات غير المشاهدة",
        "Whole season" to "الموسم كاملًا",
        "Arabic subtitles" to "ترجمة عربية",
        "Exact resume" to "استئناف دقيق",
        "Opt-in diagnostics" to "تشخيصات اختيارية",
        "No credentials or URLs" to "بدون بيانات دخول أو روابط",
        "● Local only · No telemetry · Nothing sent automatically" to "● محلي فقط · بدون تتبع · لا يُرسل شيء تلقائيًا",
        "Diagnostics report" to "تقرير التشخيصات",
        "Stutter trace capture" to "التقاط تتبع التقطيع",
        "Start, do the exact stuttering action, then tap Stop on the red pill. Local only, no titles or URLs." to "ابدأ، نفّذ الحركة التي تقطّع بالضبط، ثم اضغط إيقاف على الشريط الأحمر. محلي فقط، بدون عناوين أو روابط.",
        "Stop & share trace" to "إيقاف ومشاركة التتبع",
        "Stop" to "إيقاف",
        "Share trace…" to "مشاركة التتبع…",
        "Copy trace" to "نسخ التتبع",
        "Last trace ready" to "آخر تتبع جاهز",
        "You check it before sharing" to "تراجعه قبل المشاركة",
        "Create report" to "إنشاء التقرير",
        "Creating…" to "جارٍ الإنشاء…",
        "Report preview" to "معاينة التقرير",
        "Check everything before you share it" to "راجع كل شيء قبل مشاركته",
        "Jank frames" to "إطارات التقطيع",
        "Diagnostics collection is off. Turn it on, scroll Home or Series, then create again." to "جمع التشخيصات متوقف. شغّله، مرّر في الرئيسية أو المسلسلات، ثم أنشئ التقرير مجددًا.",
        "No frame samples yet. Scroll Home or Series, then create the report again." to "لا توجد عينات إطارات بعد. مرّر في الرئيسية أو المسلسلات، ثم أنشئ التقرير مجددًا.",
        "pink = slow" to "الوردي = بطيء",
        "Updater state" to "حالة المحدّث",
        "Cast log (redacted)" to "سجل البث للتلفاز (منقّح)",
        "No cast relay events recorded." to "لا توجد أحداث بث للتلفاز مسجلة.",
        "Not included: passwords · server address · history" to "غير مشمول: كلمات المرور · عنوان الخادم · السجل",
        "Share report…" to "مشاركة التقرير…",
        "Copy report" to "نسخ التقرير",
        "Report copied" to "تم نسخ التقرير",
        "Not now" to "ليس الآن",
        "Not now — you choose if/when it leaves your phone" to "ليس الآن — أنت تختار إن ومتى يغادر هاتفك",
        "Crash report saved" to "تم حفظ تقرير التعطل",
        "Saved on this phone only. Nothing was sent automatically." to "محفوظ على هذا الهاتف فقط. لم يُرسل أي شيء تلقائيًا.",
        "View report" to "عرض التقرير",
        "Streamora crashed last time" to "تعطل Streamora في المرة الماضية",
        "The crash reason was saved on this phone only, with private details removed. Nothing was sent automatically." to "تم حفظ سبب التعطل على هذا الهاتف فقط، مع إزالة التفاصيل الخاصة. لم يُرسل أي شيء تلقائيًا.",
        "Not included: password · username · server address · watched titles · history · pairing codes" to "غير مشمول: كلمة المرور · اسم المستخدم · عنوان الخادم · العناوين المشاهدة · السجل · رموز الاقتران",
        "Delete report" to "حذف التقرير",
        "Not now keeps it in Settings, under Diagnostics report." to "«ليس الآن» يُبقيه في الإعدادات، ضمن تقرير التشخيصات.",
        // ---- audit subset D: Settings groups & rows ----
        "About" to "حول التطبيق",
        "Version • check for updates" to "الإصدار • التحقق من التحديثات",
        "Catalog refresh" to "تحديث الكتالوج",
        "Auto-refresh • server health" to "تحديث تلقائي • حالة الخادم",
        "Downloads & storage" to "التنزيلات والتخزين",
        "Folder • Wi-Fi only • schedule • speed" to "المجلد • Wi-Fi فقط • الجدولة • السرعة",
        "Player extras" to "إضافات المشغّل",
        "Subtitles • audio • Skip Intro" to "الترجمة • الصوت • تخطي المقدمة",
        "PIN • parental • kids mode" to "الرقم السري • الرقابة • وضع الأطفال",
        "Cache • history • export / import" to "الذاكرة المؤقتة • السجل • تصدير / استيراد",
        "Buffer • format • user agent" to "التخزين المؤقت • الصيغة • وكيل المستخدم",
        "No settings found" to "لا توجد إعدادات مطابقة",
        "Try “buffer”, “theme” or “PIN”" to "جرّب «buffer» أو «theme» أو «PIN»",
        "Who's watching" to "من يشاهد؟",
        "try \"buffer\"" to "جرّب «buffer»",
        "Connected" to "متصل",
        "Kids" to "أطفال",
        "Teen" to "مراهقون",
        "Adult" to "بالغون",
        "On" to "مفعّل",
        "Calmer animation everywhere" to "حركة أهدأ في كل مكان",
        "Stronger text and borders" to "نص وحدود أوضح",
        "Arabic includes full RTL layout, Arabic search and Arabic subtitle defaults." to "تشمل العربية تخطيط RTL كاملًا وبحثًا بالعربية وترجمة عربية افتراضية.",
        "Nebula Silk: glowy aurora artwork. Aurora: glass, moving lights. Classic: previous look." to "Nebula Silk: أعمال فنية متوهجة. Aurora: زجاج وأضواء متحركة. Classic: المظهر السابق.",
        "Wallpaper colors" to "ألوان الخلفية",
        "Auto (max)" to "تلقائي (الأقصى)",
        "Auto uses your panel's highest rate (120/90Hz if available)." to "يستخدم تلقائيًا أعلى معدل لشاشتك (120/90 هرتز إن توفر).",
        "System default" to "افتراضي النظام",
        "English" to "الإنجليزية",
        "Classic" to "كلاسيك",
        "Featured card style" to "نمط بطاقة المميز",
        "Pick how Featured titles look on Home." to "اختر شكل العناوين المميزة في الرئيسية.",
        "Cinematic card" to "بطاقة سينمائية",
        "Tilted" to "مائل",
        "Immersive angled card" to "بطاقة مائلة غامرة",
        "Applies to Home Featured only. Animation v2 bounce stays the same." to "ينطبق على المميز في الرئيسية فقط. تبقى حركة Animation v2 كما هي.",
        "Title card style" to "نمط بطاقات العناوين",
        "Pick how title cards look everywhere." to "اختر شكل بطاقات العناوين في كل مكان.",
        "Accent Cards" to "بطاقات بلون التمييز",
        "Calm panels that follow your accent, no glow" to "لوحات هادئة تتبع لون التمييز، بدون توهج",
        "Art Colour Cards" to "بطاقات بألوان الملصق",
        "Poster colours on every title card, no glow" to "ألوان الملصق على كل بطاقة، بدون توهج",
        "Classic Cards" to "البطاقات الكلاسيكية",
        "Dark panels, accent outline" to "لوحات داكنة وحدود بلون التمييز",
        "Sunset" to "غروب",
        "Ocean" to "محيط",
        "Emerald" to "زمردي",
        "Crimson" to "قرمزي",
        "Royal" to "ملكي",
        "Mono" to "أحادي",
        "Deep Ocean Glow" to "توهج المحيط العميق",
        "Indigo" to "نيلي",
        "Teal" to "أخضر مزرق",
        "Violet" to "بنفسجي",
        "Amber" to "كهرماني",
        "Rose" to "وردي",
        "Low" to "منخفض",
        "Default" to "افتراضي",
        "High" to "عالٍ",
        "Vod" to "أفلام",
        "Custom" to "مخصص",
        "Smart TV" to "تلفاز ذكي",
        "Live format" to "صيغة البث المباشر",
        "Buffer" to "التخزين المؤقت",
        "Higher buffer = fewer stalls, slower start." to "تخزين مؤقت أكبر = توقفات أقل وبدء أبطأ.",
        "Save user agent" to "حفظ وكيل المستخدم",
        "User agent saved" to "تم حفظ وكيل المستخدم",
        "Auto picture-in-picture" to "صورة داخل صورة تلقائيًا",
        "Shrink to PiP when you leave the app" to "تصغير إلى PiP عند مغادرة التطبيق",
        "Keep screen on" to "إبقاء الشاشة مضيئة",
        "No screen sleep while playing" to "لا تنطفئ الشاشة أثناء التشغيل",
        "Match frame rate" to "مطابقة معدل الإطارات",
        "Display follows video fps (24fps film → 120/72/48Hz), less judder" to "تتبع الشاشة إطارات الفيديو (فيلم 24 إطارًا ← 120/72/48 هرتز)، اهتزاز أقل",
        "Extra player gestures" to "إيماءات مشغّل إضافية",
        "Long-press 2x • swipe to seek • pinch zoom" to "ضغط مطوّل 2x • اسحب للتنقل • قرّب بإصبعين",
        "Keep listening minimized / locked, with notification controls" to "تابع الاستماع عند التصغير / القفل، مع تحكم بالإشعارات",
        "Automatic refresh" to "التحديث التلقائي",
        "On app open when due, never mid-session" to "عند فتح التطبيق عند الاستحقاق، أبدًا أثناء الجلسة",
        "Change refresh frequency" to "تغيير تكرار التحديث",
        "Refresh catalog now" to "تحديث الكتالوج الآن",
        "Live TV, then Movies, then Series" to "البث المباشر، ثم الأفلام، ثم المسلسلات",
        "Server health" to "حالة الخادم",
        "Ping server, check account" to "اختبار الخادم والتحقق من الحساب",
        "Check" to "فحص",
        "Checking…" to "جارٍ الفحص…",
        "Checking for updates…" to "جارٍ التحقق من التحديثات…",
        "Check for updates" to "التحقق من التحديثات",
        "Checks automatically • patch notes included" to "يتحقق تلقائيًا • ملاحظات التحديث مضمنة",
        "No active profile" to "لا يوجد ملف نشط",
        "Measuring…" to "جارٍ القياس…",
        "Measuring download storage…" to "جارٍ قياس تخزين التنزيلات…",
        "Folder" to "المجلد",
        "App folder (private)" to "مجلد التطبيق (خاص)",
        "Change" to "تغيير",
        "Wait for Wi-Fi, pause if it drops" to "انتظار Wi-Fi، وإيقاف مؤقت عند انقطاعه",
        "Download schedule" to "جدولة التنزيلات",
        "Only run inside chosen hours" to "التشغيل داخل الساعات المختارة فقط",
        "Start hour" to "ساعة البدء",
        "End hour" to "ساعة الانتهاء",
        "Downloads will use the app folder" to "ستستخدم التنزيلات مجلد التطبيق",
        "Couldn't keep access to that folder" to "تعذّر الاحتفاظ بالوصول إلى ذلك المجلد",
        "Auto-play next episode" to "تشغيل الحلقة التالية تلقائيًا",
        "Countdown at episode end, tap to cancel" to "عدّ تنازلي في نهاية الحلقة، اضغط للإلغاء",
        "Resume last live channel" to "استئناف آخر قناة مباشرة",
        "Reopen it when the app starts" to "إعادة فتحها عند بدء التطبيق",
        "Playback stats overlay" to "طبقة إحصائيات التشغيل",
        "Resolution, bitrate, codec, buffer" to "الدقة ومعدل البت والترميز والتخزين المؤقت",
        "Skip Intro & Next Episode" to "تخطي المقدمة والحلقة التالية",
        "Exact timestamps only — no data, no button" to "طوابع زمنية دقيقة فقط — بلا بيانات، بلا زر",
        "Dark box behind text" to "مربع داكن خلف النص",
        "Thicker text" to "نص أسمك",
        "Dark edge over bright scenes" to "حافة داكنة فوق المشاهد الساطعة",
        // ---- audit subset D: security, data, backup, sync ----
        "App lock is on (PIN + fingerprint/face when available)." to "قفل التطبيق مفعّل (رقم سري + بصمة/وجه عند التوفر).",
        "Only favorites are shown; exit needs the parental PIN" to "تظهر المفضلة فقط؛ الخروج يحتاج رقم الرقابة الأبوية",
        "Set a parental PIN first (below), then enable kids mode" to "عيّن رقم الرقابة الأبوية أولًا (بالأسفل)، ثم فعّل وضع الأطفال",
        "Set a parental PIN first" to "عيّن رقم الرقابة الأبوية أولًا",
        "Adult categories are hidden behind your PIN." to "الفئات الخاصة بالبالغين مخفية خلف رقمك السري.",
        "Hide adult categories and channels behind a 4-digit PIN." to "إخفاء فئات وقنوات البالغين خلف رقم سري من ٤ أرقام.",
        "Set PIN and enable" to "تعيين الرقم والتفعيل",
        "Set parental PIN" to "تعيين رقم الرقابة الأبوية",
        "Enter PIN to turn off" to "أدخل الرقم السري للإيقاف",
        "Enter app PIN to turn off" to "أدخل رقم قفل التطبيق للإيقاف",
        "Parental control on" to "تم تفعيل الرقابة الأبوية",
        "App lock on" to "تم تفعيل قفل التطبيق",
        "Cache" to "الذاكرة المؤقتة",
        "Measuring cache…" to "جارٍ قياس الذاكرة المؤقتة…",
        "Clear catalog" to "مسح الكتالوج",
        "Clear media" to "مسح الوسائط",
        "Clearing…" to "جارٍ المسح…",
        "Catalog cache cleared — reloading catalog" to "تم مسح ذاكرة الكتالوج — جارٍ إعادة تحميله",
        "Poster, trailer, playback & subtitle cache cleared" to "تم مسح ذاكرة الملصقات والمقاطع والتشغيل والترجمة",
        "Downloads, settings and profiles are never touched by cache clears." to "التنزيلات والإعدادات والملفات لا تتأثر أبدًا بمسح الذاكرة المؤقتة.",
        "Tap to clear that list." to "اضغط لمسح تلك القائمة.",
        "Backup" to "النسخة الاحتياطية",
        "Encrypted" to "مشفرة",
        "Export excludes passwords • Encrypted includes them, locked with a passphrase • Import previews first." to "التصدير يستثني كلمات المرور • المشفرة تشملها مقفلة بعبارة مرور • الاستيراد يعاين أولًا.",
        "History" to "السجل",
        "Favorites" to "المفضلة",
        "Continue" to "متابعة",
        "History cleared" to "تم مسح السجل",
        "Favorites cleared" to "تم مسح المفضلة",
        "Cleared" to "تم المسح",
        "Diagnostics cleared" to "تم مسح التشخيصات",
        "Copy source link" to "نسخ رابط المصدر",
        "FFmpeg source link copied" to "تم نسخ رابط مصدر FFmpeg",
        "Loading notices…" to "جارٍ تحميل الإشعارات…",
        "The backup is locked with this passphrase and includes profile passwords. Without the passphrase it cannot be restored — there is no recovery." to "النسخة مقفلة بعبارة المرور هذه وتشمل كلمات مرور الملفات. بدون عبارة المرور لا يمكن استعادتها — لا يوجد استرداد.",
        "Import backup" to "استيراد نسخة احتياطية",
        "Unlocking…" to "جارٍ فتح القفل…",
        "This backup is encrypted. Enter its passphrase to preview what it contains — nothing is imported yet." to "هذه النسخة مشفرة. أدخل عبارة مرورها لمعاينة محتواها — لم يُستورد شيء بعد.",
        "Import this backup?" to "استيراد هذه النسخة؟",
        "Encrypted backup preview" to "معاينة النسخة المشفرة",
        "Backup preview" to "معاينة النسخة",
        "Importing…" to "جارٍ الاستيراد…",
        "Backup imported" to "تم استيراد النسخة",
        "Viewer profiles" to "ملفات المشاهدين",
        "Taste signals" to "إشارات الذوق",
        "My List groups" to "مجموعات قائمتي",
        "Hidden categories" to "الفئات المخفية",
        "Search history" to "سجل البحث",
        "Reminders" to "التذكيرات",
        "Downloads (metadata)" to "التنزيلات (بيانات وصفية)",
        "Unnamed profile" to "ملف بلا اسم",
        "Profile passwords are included and will be restored." to "كلمات مرور الملفات مضمنة وستُستعاد.",
        "No passwords in this backup — re-enter each profile password after importing." to "لا كلمات مرور في هذه النسخة — أعد إدخال كلمة مرور كل ملف بعد الاستيراد.",
        "Downloaded files are not in the backup; their entries return and Retry re-downloads them." to "الملفات المنزّلة ليست في النسخة؛ تعود إدخالاتها وإعادة المحاولة تنزّلها مجددًا.",
        "Settings from the backup replace current settings. PINs, kids mode and the download folder stay as they are on this device." to "إعدادات النسخة تحل محل الإعدادات الحالية. الأرقام السرية ووضع الأطفال ومجلد التنزيلات تبقى كما هي على هذا الجهاز.",
        "Catalog and rating caches are not backed up; they rebuild on the next refresh." to "ذاكرة الكتالوج والتقييمات لا تُنسخ؛ تُبنى مجددًا عند التحديث التالي.",
        "Backup exported (no passwords)" to "تم تصدير النسخة (بدون كلمات مرور)",
        "Encrypted backup exported (passwords included)" to "تم تصدير النسخة المشفرة (تشمل كلمات المرور)",
        "Export failed" to "فشل التصدير",
        "Import failed" to "فشل الاستيراد",
        "Diagnostics exported (no credentials or URLs)" to "تم تصدير التشخيصات (بدون بيانات دخول أو روابط)",
        "Safe debug report saved (no credentials or URLs)" to "تم حفظ تقرير تصحيح آمن (بدون بيانات دخول أو روابط)",
        "FFmpeg audio decoder (LGPL)" to "مفكك صوت FFmpeg (LGPL)",
        "IPTV player for your own Xtream / M3U subscription. No content included." to "مشغّل IPTV لاشتراك Xtream / M3U الخاص بك. لا يشمل أي محتوى.",
        "Favorites, Continue, resume every device" to "المفضلة والمتابعة والاستئناف على كل جهاز",
        "Syncing… • Favorites, Continue, resume every device" to "جارٍ المزامنة… • المفضلة والمتابعة والاستئناف على كل جهاز",
        "On • Favorites, Continue, resume every device" to "مفعّلة • المفضلة والمتابعة والاستئناف على كل جهاز",
        "Off • Favorites, Continue, resume every device" to "متوقفة • المفضلة والمتابعة والاستئناف على كل جهاز",
        "Encrypted on this phone before it leaves. Streamora Sync only ever stores scrambled data." to "تُشفّر على هذا الهاتف قبل مغادرتها. مزامنة Streamora تخزّن بيانات مشوّشة فقط.",
        "Copy" to "نسخ",
        "Pairing code copied — keep it private" to "تم نسخ رمز الاقتران — حافظ على خصوصيته",
        "Last synced" to "آخر مزامنة",
        "Devices" to "الأجهزة",
        "Debug export" to "تصدير التصحيح",
        "Share a safe report" to "مشاركة تقرير آمن",
        "Syncing…" to "جارٍ المزامنة…",
        "Will sync after playback" to "ستتم المزامنة بعد التشغيل",
        "Sync is off — your data stays on this phone" to "المزامنة متوقفة — بياناتك تبقى على هذا الهاتف",
        "Create code" to "إنشاء رمز",
        "Join code" to "رمز الانضمام",
        "Join" to "انضم",
        "Streamora Sync on — copy the code to your other device" to "تم تفعيل مزامنة Streamora — انسخ الرمز إلى جهازك الآخر",
        "Joining Streamora Sync…" to "جارٍ الانضمام إلى مزامنة Streamora…",
        "That code doesn't look complete — check it and try again." to "يبدو أن الرمز غير مكتمل — تحقق منه وحاول مجددًا.",
        "Enter the pairing code from your other device. This phone joins that vault and pulls its favorites, Continue, resume, history, settings. Treat the code like a password — anyone with it can join." to "أدخل رمز الاقتران من جهازك الآخر. ينضم هذا الهاتف إلى تلك الخزنة ويسحب المفضلة والمتابعة والاستئناف والسجل والإعدادات. عامل الرمز ككلمة مرور — أي شخص لديه يمكنه الانضمام.",
        "Create a new code?" to "إنشاء رمز جديد؟",
        "Keep mine" to "الاحتفاظ برمزي",
        "New code created — other devices need it to keep syncing" to "تم إنشاء رمز جديد — تحتاجه الأجهزة الأخرى لمواصلة المزامنة",
        "This phone starts a fresh vault with a new pairing code. Your other devices keep the old code and stop syncing with this phone until you enter the new code on them. Nothing on this phone is deleted." to "يبدأ هذا الهاتف خزنة جديدة برمز اقتران جديد. تحتفظ أجهزتك الأخرى بالرمز القديم وتتوقف عن المزامنة مع هذا الهاتف حتى تدخل الرمز الجديد عليها. لا يُحذف شيء على هذا الهاتف.",
        "Sync problem • Tap to check" to "مشكلة في المزامنة • اضغط للتحقق",
        "Never" to "أبدًا",
        "Just now" to "الآن",
        "just now" to "الآن",
        // ---- audit subset D: toasts, player descriptions,
        // notifications, shared button/chip labels ----
        "App language needs Android 13+" to "لغة التطبيق تحتاج Android 13+",
        "Couldn't share this download" to "تعذّرت مشاركة هذا التنزيل",
        "Download exported" to "تم تصدير التنزيل",
        "Nothing was downloading" to "لم يكن هناك تنزيل جارٍ",
        "Resuming download…" to "جارٍ استئناف التنزيل…",
        "This stream can't be downloaded" to "لا يمكن تنزيل هذا البث",
        "Too late for a reminder" to "فات وقت التذكير",
        "Voice search is not available on this device" to "البحث الصوتي غير متاح على هذا الجهاز",
        "Episodes still loading…" to "الحلقات ما زالت تُحمّل…",
        "Picture in picture" to "صورة داخل صورة",
        "Lock controls" to "قفل عناصر التحكم",
        "Unlock controls" to "فتح عناصر التحكم",
        "Back 10 seconds" to "رجوع ١٠ ثوانٍ",
        "Forward 10 seconds" to "تقديم ١٠ ثوانٍ",
        "Previous channel" to "القناة السابقة",
        "Close channel list" to "إغلاق قائمة القنوات",
        "TV volume" to "صوت التلفاز",
        "Remind me" to "ذكّرني",
        "Delete group" to "حذف المجموعة",
        "Rename group" to "إعادة تسمية المجموعة",
        "Save group name" to "حفظ اسم المجموعة",
        "Export download" to "تصدير التنزيل",
        "Retry download" to "إعادة محاولة التنزيل",
        "Close see all" to "إغلاق عرض الكل",
        "Hide/show categories" to "إخفاء/إظهار الفئات",
        "Parental lock" to "قفل الرقابة الأبوية",
        "Read full episode description" to "قراءة وصف الحلقة كاملًا",
        "Remove from Live Now" to "إزالة من مباشر الآن",
        "Selected season" to "الموسم المحدد",
        "Toggle layout" to "تبديل التخطيط",
        "See all" to "عرض الكل",
        "Clear all" to "مسح الكل",
        "Loading…" to "جارٍ التحميل…",
        "Watch" to "مشاهدة",
        "Dismiss" to "تجاهل",
        "Seek bar" to "شريط التنقل",
        "Expanded" to "موسّع",
        "Collapsed" to "مطوي",
        "FFmpeg • LGPL-2.1-or-later" to "FFmpeg • LGPL-2.1 أو أحدث",
        // ---- v229 slice 8: dialog/empty/snackbar/
        // notification/TalkBack leaks ----
        "Delete all downloads?" to "حذف كل التنزيلات؟",
        "Delete download?" to "حذف التنزيل؟",
        "Delete profile?" to "حذف الملف؟",
        "Downloads · frees space" to "التنزيلات · تحرير مساحة",
        "Enter app PIN" to "أدخل رقم قفل التطبيق",
        "Enter parental PIN to exit kids mode" to "أدخل رقم الرقابة الأبوية للخروج من وضع الأطفال",
        "Hide / show categories" to "إخفاء / إظهار الفئات",
        "Hide rows, reorder discovery rows" to "إخفاء الصفوف وإعادة ترتيب صفوف الاكتشاف",
        "Home row" to "صف الرئيسية",
        "Order titles" to "ترتيب العناوين",
        "Protected" to "محمي",
        "Random pick, your rules" to "اختيار عشوائي، بقواعدك",
        "Stop all downloads?" to "إيقاف كل التنزيلات؟",
        "Tap a category to toggle it" to "اضغط فئة لتبديلها",
        "Viewer profile" to "ملف المشاهد",
        "Profile" to "الملف",
        "Versions" to "الإصدارات",
        "Copies" to "النسخ",
        "Decade" to "العقد",
        "Rating" to "التقييم",
        "Year" to "السنة",
        "Choose channel" to "اختر قناة",
        "Catalog not loaded yet" to "لم يتم تحميل الكتالوج بعد",
        "Load your catalog, then find anything instantly" to "حمّل الكتالوج، ثم ابحث عن أي شيء فورًا",
        "Typo-proof · Arabic & English · people too" to "يتحمل الأخطاء · عربي وإنجليزي · والأشخاص أيضًا",
        "Continue watching and My List keep their place; discovery rows (including Recently watched) move with the arrows. Order and hidden rows are saved." to "تبقى متابعة المشاهدة وقائمتي في مكانهما؛ تتحرك صفوف الاكتشاف (بما فيها شوهد مؤخرًا) بالأسهم. يُحفظ الترتيب والصفوف المخفية.",
        "One card per title — pick the exact copy to open. FHD is recommended; 4K is heaviest." to "بطاقة واحدة لكل عنوان — اختر النسخة الدقيقة لفتحها. يُنصح بـ FHD؛ و4K هو الأثقل.",
        "Their My List, history, continue watching, groups and taste on this server are deleted. Other viewers and downloads are not touched." to "تُحذف قائمته وسجله ومتابعته ومجموعاته وذوقه على هذا الخادم. لا تتأثر المشاهدين الآخرين ولا التنزيلات.",
        "This removes the whole row. You can undo right after." to "يزيل هذا الصف كاملًا. يمكنك التراجع مباشرة بعد ذلك.",
        "No downloads yet. Use the download button on a movie or episode." to "لا تنزيلات بعد. استخدم زر التنزيل على فيلم أو حلقة.",
        "No favorites yet. A grown-up can add favorites, then they will show here." to "لا مفضلة بعد. يمكن لشخص بالغ إضافة المفضلة، ثم ستظهر هنا.",
        "No items match." to "لا توجد عناصر مطابقة.",
        "No live channels are available for multi-view on this profile." to "لا توجد قنوات مباشرة متاحة للعرض المتعدد على هذا الملف.",
        "No recordings yet. Open the TV Guide and tap Record on a programme." to "لا تسجيلات بعد. افتح دليل القنوات واضغط تسجيل على برنامج.",
        "Nothing loaded yet. Tap refresh." to "لم يُحمّل شيء بعد. اضغط تحديث.",
        "No titles match your search/filter." to "لا توجد عناوين مطابقة لبحثك/الفلتر.",
        "Nothing matches this filter in your list." to "لا شيء يطابق هذا الفلتر في قائمتك.",
        "Your list is empty. Tap the heart on any title to add it." to "قائمتك فارغة. اضغط القلب على أي عنوان لإضافته.",
        "Channels you watch will appear here with their programme guide." to "ستظهر هنا القنوات التي تشاهدها مع دليل برامجها.",
        "No live channels are available on this profile." to "لا توجد قنوات مباشرة متاحة على هذا الملف.",
        "Favorite some live channels and their programme guide will appear here." to "أضف قنوات مباشرة إلى المفضلة وسيظهر دليل برامجها هنا.",
        "Removed from Continue Watching" to "أُزيل من متابعة المشاهدة",
        "Removed from Recently Watched" to "أُزيل من شوهد مؤخرًا",
        "Removed from Live Now" to "أُزيل من مباشر الآن",
        "Continue Watching cleared" to "تم مسح متابعة المشاهدة",
        "Recently Watched cleared" to "تم مسح شوهد مؤخرًا",
        "Collapse seasons" to "طي المواسم",
        "Expand seasons" to "توسيع المواسم",
        "Hide password" to "إخفاء كلمة المرور",
        "Show password" to "إظهار كلمة المرور",
        "Hidden" to "مخفي",
        "Shown" to "ظاهر",
        "Close categories" to "إغلاق الفئات",
        "Open categories" to "فتح الفئات",
        "Collapse facts" to "طي الحقائق",
        "Expand facts" to "توسيع الحقائق",
        "Watched. Tap to mark unwatched" to "تمت مشاهدته. اضغط لتحديد كغير مشاهد",
        "Mark episode watched" to "تحديد الحلقة كمشاهدة",
        "Pause download" to "إيقاف التنزيل مؤقتًا",
        "Add to My List" to "إضافة إلى قائمتي",
        "Remove from My List" to "إزالة من قائمتي",
        "Pause on TV" to "إيقاف مؤقت على التلفاز",
        "Play on TV" to "تشغيل على التلفاز",
        "Collapse room options" to "طي خيارات الغرفة",
        "Expand room options" to "توسيع خيارات الغرفة",
        "Sound on" to "الصوت مفعّل",
        "Sound off" to "الصوت متوقف",
        "Room options" to "خيارات الغرفة",
        "Scheduled pause" to "إيقاف مجدول",
        "Recording ready to start" to "التسجيل جاهز للبدء",
        "Open Streamora to start the scheduled recording." to "افتح Streamora لبدء التسجيل المجدول.",
        "Streamora download" to "تنزيل Streamora",
        "Download complete" to "اكتمل التنزيل",
        "Download failed" to "فشل التنزيل",
        "Casting to TV" to "البث إلى التلفاز",
        "Streamora is relaying to your TV" to "Streamora يبث إلى تلفازك",
        "Stop casting" to "إيقاف البث",
        "Send anyway" to "إرسال على أي حال",
        "Couldn't play through your phone, and this stream's address contains your server login. Sending it directly gives that login to the TV. Tap \"Send anyway\" only if you trust this TV." to "تعذّر التشغيل عبر هاتفك، وعنوان هذا البث يحتوي على بيانات دخول خادمك. إرساله مباشرة يعطي تلك البيانات للتلفاز. اضغط «إرسال على أي حال» فقط إذا كنت تثق بهذا التلفاز.",
        "Plays through your phone so your server login never reaches the TV. Keep Streamora open while casting." to "يُشغّل عبر هاتفك حتى لا تصل بيانات دخول خادمك إلى التلفاز أبدًا. أبقِ Streamora مفتوحًا أثناء البث.",
        "Couldn't check for updates (offline?)" to "تعذّر التحقق من التحديثات (غير متصل؟)",
        "You're on the latest version" to "أنت على أحدث إصدار",
        "Couldn't reach the update server (network name lookup failed)" to "تعذّر الوصول إلى خادم التحديثات (فشل البحث عن اسم الشبكة)",
        "Update check failed (secure connection error)" to "فشل التحقق من التحديثات (خطأ في الاتصال الآمن)",
        "Update check timed out — try again" to "انتهت مهلة التحقق من التحديثات — حاول مجددًا",
        "Update information was unreadable — try again later" to "كانت معلومات التحديث غير قابلة للقراءة — حاول لاحقًا",
        "Downloading…" to "جارٍ التنزيل…",
        "Download failed — check connection and try again" to "فشل التنزيل — تحقق من الاتصال وحاول مجددًا",
        "Allow Streamora to install updates, then tap Update again" to "اسمح لـ Streamora بتثبيت التحديثات، ثم اضغط تحديث مجددًا",
        "Installing update…" to "جارٍ تثبيت التحديث…",
        "Opening Android installer… tap Install" to "جارٍ فتح مثبّت Android… اضغط تثبيت",
        "Update installed — reopen Streamora" to "تم تثبيت التحديث — أعد فتح Streamora",
        "Update install failed — tap Update to try again" to "فشل تثبيت التحديث — اضغط تحديث للمحاولة مجددًا",
        "Confirm the update to finish installing" to "أكّد التحديث لإنهاء التثبيت",
        "Update installed" to "تم تثبيت التحديث",
        "Allow" to "سماح",
        "Cancel scheduled pause" to "إلغاء الإيقاف المجدول",
        "Cancelling keeps your current catalog." to "الإلغاء يُبقي الكتالوج الحالي.",
        "Catch-up · behind live" to "إعادة · خلف المباشر",
        "Chat & reactions" to "المحادثة والتفاعلات",
        "Checking full filmography…" to "جارٍ فحص الأعمال الكاملة…",
        "Enter room code" to "أدخل رمز الغرفة",
        "Enter the full room code from the host." to "أدخل رمز الغرفة الكامل من المضيف.",
        "Finding similar titles…" to "جارٍ البحث عن عناوين مشابهة…",
        "Following" to "تتابعه",
        "New from Following" to "عناوين جديدة من الممثلين الذين تتابعهم",
        "For Chromecast and Google TV." to "لـ Chromecast وGoogle TV.",
        "Incorrect PIN" to "رقم سري غير صحيح",
        "It stays in the app — no YouTube app needed." to "يبقى داخل التطبيق — لا حاجة لتطبيق YouTube.",
        "Loading programme guide…" to "جارٍ تحميل دليل البرامج…",
        "Message…" to "رسالة…",
        "Next Episode" to "الحلقة التالية",
        "No equalizer presets on this device." to "لا توجد إعدادات معادل جاهزة على هذا الجهاز.",
        "No exact title? We show closest — never a dead end." to "لا عنوان مطابق؟ نعرض الأقرب — بلا طريق مسدود أبدًا.",
        "No messages yet — say hi" to "لا رسائل بعد — قل مرحبًا",
        "No programme guide available for this channel." to "لا يوجد دليل برامج لهذه القناة.",
        "No similar titles found on your server." to "لم يتم العثور على عناوين مشابهة على خادمك.",
        "On TV" to "على التلفاز",
        "On TV now" to "يُعرض الآن على التلفاز",
        "Next channel" to "القناة التالية",
        "Channels" to "القنوات",
        "Hide list" to "إخفاء القائمة",
        "PINs do not match" to "الرقمان السريان غير متطابقين",
        "Paused — a member is buffering…" to "متوقف مؤقتًا — أحد الأعضاء يحمّل…",
        "ROOM CODE" to "رمز الغرفة",
        "Random pick from your catalog" to "اختيار عشوائي من الكتالوج",
        "Seeking on TV…" to "جارٍ التنقل على التلفاز…",
        "Stop · resume on phone" to "إيقاف · استئناف على الهاتف",
        "Streamora is locked" to "Streamora مقفل",
        "Subtitle look" to "مظهر الترجمة",
        "Tap to play" to "اضغط للتشغيل",
        "Live channels are sent to Samsung as TS for DLNA." to
            "تُرسل القنوات المباشرة إلى Samsung بصيغة TS عبر DLNA.",
        "That name is already used on this server." to "هذا الاسم مستخدم بالفعل على هذا الخادم.",
        "The full guide is empty for this channel." to "الدليل الكامل فارغ لهذه القناة.",
        "Tune recommendations" to "توصيات Tune",
        "Best quality the stream offers" to "أفضل جودة يقدمها البث",
        "Louder, clearer voices (remembered)" to "أصوات أعلى وأوضح (يُحفظ)",
        "Original sound" to "الصوت الأصلي",
        "Pause when it finishes; no auto-next" to "إيقاف عند الانتهاء؛ بلا تالٍ تلقائي",
        "Keep downloading" to "متابعة التنزيل",
        "Add & switch" to "إضافة وتبديل",
        "Edit viewer" to "تعديل المشاهد",
        "Save" to "حفظ",
        "Save changes" to "حفظ التغييرات",
        "Set PIN" to "تعيين الرقم السري",
        "Favorite groups" to "مجموعات المفضلة",
        "Exit kids mode" to "الخروج من وضع الأطفال",
        "Connecting…" to "جارٍ الاتصال…",
        "Showing everything" to "عرض كل شيء",
        "Picking…" to "جارٍ الاختيار…",
        "Surprise me" to "فاجئني",
        "Paused — tap Resume to continue." to "متوقف مؤقتًا — اضغط استئناف للمتابعة.",
        "Waiting for Wi-Fi (Wi-Fi-only downloads)." to "بانتظار Wi-Fi (التنزيل عبر Wi-Fi فقط).",
        "Waiting for an unmetered connection — Data saver is on and this network is metered." to "بانتظار اتصال غير محدود — توفير البيانات مفعّل وهذه الشبكة محدودة.",
        "Not enough free space" to "لا توجد مساحة حرة كافية",
        "Tap Retry to resume this download." to "اضغط إعادة المحاولة لاستئناف هذا التنزيل.",
        "Keeps the stream to your TV alive in the background" to "يُبقي البث إلى تلفازك يعمل في الخلفية",
        "Playback controls while Streamora is minimized" to "عناصر تحكم التشغيل أثناء تصغير Streamora",
        "Downloaded files can't be cast — Chromecast can't reach phone storage." to "لا يمكن بث الملفات المنزّلة — لا يستطيع Chromecast الوصول إلى تخزين الهاتف.",
        "MKV usually won't play on Chromecast's default receiver. Try an FHD/MP4 or HLS copy if your server has one." to "عادةً لا يعمل MKV على مستقبل Chromecast الافتراضي. جرّب نسخة FHD/MP4 أو HLS إن وجدت على خادمك.",
        "Raw TS casting is unreliable. If it fails, switch Live format to HLS in Settings and cast again." to "بث TS الخام غير موثوق. إن فشل، بدّل صيغة البث المباشر إلى HLS في الإعدادات وابث مجددًا.",
        "This stream can't be cast." to "لا يمكن بث هذا البث.",
        "Live channel" to "قناة مباشرة",
        "Movie" to "فيلم",
        // Brand/code labels: identity in Arabic, listed so
        // the missing-key guard stays total.
        "Streamora" to "Streamora",
        "STREAMORA" to "STREAMORA",
        "AR" to "AR",
        "IMDb" to "IMDb",
        "TMDB" to "TMDB",
        "Chromecast" to "Chromecast",
        "Samsung TV · DLNA" to "Samsung TV · DLNA",
        "XXXX-XXXX-XXXX" to "XXXX-XXXX-XXXX",
        "LIVE" to "مباشر",
        "WATCHED" to "تمت مشاهدته",
        "LIVE PREVIEW" to "معاينة مباشرة",
        "Did you mean: " to "هل تقصد: ",
        "current viewer" to "المشاهد الحالي",
        "this download" to "هذا التنزيل",
        "this downloaded movie" to "هذا الفيلم المنزّل",
        // Genre chips (dynamic catalog values, central chip t()).
        "Action" to "أكشن",
        "Animation" to "رسوم متحركة",
        "Sci-Fi" to "خيال علمي",
        "Comedy" to "كوميديا",
        "Drama" to "دراما",
        "Horror" to "رعب",
        "Romance" to "رومانسية",
        "Thriller" to "إثارة",
        "Crime" to "جريمة",
        "Documentary" to "وثائقي",
        "Family" to "عائلي",
        "Fantasy" to "فانتازيا",
        "Mystery" to "غموض",
        "War" to "حرب",
        "Western" to "غربي",
        "Music" to "موسيقى",
        "Adventure" to "مغامرات",
        "Grouped" to "مجمّعة",
        "Every copy" to "كل نسخة",
        "Older" to "أقدم",
        "No tag" to "بدون وسم",
        "Unwatched" to "غير مشاهد",
        "Like" to "يعجبني",
        "Not for me" to "ليس لي",
        "Hide" to "إخفاء",
        "From" to "من",
        "To" to "إلى",
        "Recently added" to "أُضيف حديثًا",
        "Name (A–Z)" to "الاسم (أ–ي)",
        "Loading titles…" to "جارٍ تحميل العناوين…",
        "Checking account…" to "جارٍ التحقق من الحساب…",
        "Applying new catalog…" to "جارٍ تطبيق الكتالوج الجديد…",
        "Preparing Movies and Series…" to "جارٍ تجهيز الأفلام والمسلسلات…",
        "Catalog verified" to "تم التحقق من الكتالوج",
        "Grouped shows one card per title; versions stay pickable on the title page." to "المجمّعة تعرض بطاقة واحدة لكل عنوان؛ ويمكن اختيار النسخة من صفحة العنوان.",
        "Real IMDb/TMDB ratings — titles with no known rating yet hide while a minimum is set." to "تقييمات IMDb/TMDB حقيقية — العناوين بلا تقييم معروف تُخفى عند تعيين حد أدنى.",
        "Intro skipped" to "تم تخطي المقدمة",
        "Quality: Auto" to "الجودة: تلقائي",
        "Sleep at end of episode" to "النوم عند نهاية الحلقة",
        "Equalizer unavailable" to "المعادل غير متاح",
        "Sending to TV…" to "جارٍ الإرسال إلى التلفاز…",
        "Casting owns playback — stop it first" to "البث يتحكم بالتشغيل — أوقفه أولًا",
        "Sleep timer: episode finished" to "مؤقت النوم: انتهت الحلقة",
        "Sleep timer: paused" to "مؤقت النوم: تم الإيقاف المؤقت",
        "Couldn't read that subtitle file" to "تعذّرت قراءة ملف الترجمة",
        "Screenshot saved" to "تم حفظ لقطة الشاشة",
        "Screenshot failed" to "فشل حفظ لقطة الشاشة",
        "Host moved — switching to match…" to "انتقل المضيف — جارٍ التبديل للمطابقة…",
        "Watch Together: scheduled pause" to "المشاهدة معًا: إيقاف مؤقت مجدول",
        "Watch Together: paused, a member is buffering" to "المشاهدة معًا: متوقف مؤقتًا، أحد الأعضاء يُحمّل",
        // Phase 7 audit: multi-view / guide / reminder /
        // cast-sheet / episode-card strings that reached
        // the screen in English (chips/buttons localize
        // centrally, these keys were simply missing).
        "Audio follows focus" to "الصوت يتبع التركيز",
        "All live" to "كل البث المباشر",
        "Now" to "الآن",
        "Tomorrow" to "غدًا",
        "Once" to "مرة واحدة",
        "Prev ep" to "الحلقة السابقة",
        "Next ep" to "الحلقة التالية",
        "On now" to "يُعرض الآن",
        "Your account/device allows one live connection, so multi-view stays on one channel." to "حسابك/جهازك يسمح باتصال مباشر واحد، لذا تبقى المشاهدة المتعددة على قناة واحدة.",
        "Loading guide…" to "جارٍ تحميل الدليل…",
        "No guide data for this channel." to "لا توجد بيانات دليل لهذه القناة.",
        "No guide data" to "لا توجد بيانات دليل",
        "Show more channels" to "عرض المزيد من القنوات",
        "Reminder set" to "تم تعيين التذكير",
        "Record" to "تسجيل",
        "Seek on TV" to "التقديم على التلفاز",
        "● LIVE" to "● مباشر",
        "Live edge" to "حافة البث المباشر",
        "Read more" to "اقرأ المزيد",
        "Tap to start over" to "اضغط للبدء من جديد",
        "Tap to watch catch-up" to "اضغط لمشاهدة الإعادة",
        "All categories" to "كل الفئات",
        "No channels available" to "لا توجد قنوات متاحة",
        "No favorite channels yet — tap the heart on a channel" to "لا توجد قنوات مفضلة بعد — اضغط القلب على قناة",
        "Channels you watch will appear here" to "القنوات التي تشاهدها ستظهر هنا",
        "No channels match" to "لا توجد قنوات مطابقة",
        "No programme guide" to "لا يوجد دليل برامج",
        "Downloading catalog…" to "جارٍ تنزيل الكتالوج…",
    )

    /**
     * Interpolated-string rules. Each returns null when the
     * shape does not match; order is most-specific first.
     * User content (titles, names, folder names) is carried
     * through untouched inside the Arabic frame.
     */
    private fun template(text: String): String? {

        // Diagnostics report dynamic lines.
        Regex("""^Installed version: (.+)$""").matchEntire(text)?.let {
            return "الإصدار المثبت: ${isolate(it.groupValues[1])}"
        }
        Regex("""^Last update check: (.+)$""").matchEntire(text)?.let {
            val v = it.groupValues[1]
            return "آخر تحقق من التحديث: " +
                if (v == "never") "أبدًا" else isolate(v)
        }
        Regex("""^Update available: (.+)$""").matchEntire(text)?.let {
            val v = it.groupValues[1]
            return "التحديث المتاح: " +
                if (v == "none known") "لا يوجد معروف" else isolate(v)
        }
        if (text == "Update check: running") {
            return "التحقق من التحديث: جارٍ"
        }
        Regex("""^Installer file: (.+)$""").matchEntire(text)?.let {
            return "ملف التثبيت: " + if (
                it.groupValues[1] == "present"
            ) "موجود" else "غير موجود / حُذف بعد التحديث"
        }
        Regex(
            """^([\d,٠-٩]+) frames · ([\d,٠-٩]+) janky \(([\d.]+)%\)$""",
        ).matchEntire(text)?.let {
            val g = it.groupValues
            return "${digits(g[1])} إطار · ${digits(g[2])} متقطع " +
                "(${digits(g[3])}٪)"
        }
        Regex("""^p95 frame ([\d,٠-٩]+) ms$""")
            .matchEntire(text)?.let {
                return "إطار p95 ‏${digits(it.groupValues[1])} مللي ثانية"
            }
        // Browse counts / filters (polish C).
        Regex("""^([\d,]+) titles · ([\d,]+) versions(?: · (\d+) filters on)?$""")
            .matchEntire(text)?.let {
                val g = it.groupValues
                return "${digits(g[1])} عنوان · ${digits(g[2])} نسخة" +
                    if (g[3].isNotEmpty()) " · ${digits(g[3])} عوامل تصفية مفعّلة" else ""
            }
        Regex("""^([\d,]+) items(?: · (\d+) filters on)?$""")
            .matchEntire(text)?.let {
                val g = it.groupValues
                return "${digits(g[1])} عنصر" +
                    if (g[2].isNotEmpty()) " · ${digits(g[2])} عوامل تصفية مفعّلة" else ""
            }
        Regex("""^(\d+) active$""").matchEntire(text)?.let {
            return "${digits(it.groupValues[1])} مفعّل"
        }
        Regex("""^From (\d+)$""").matchEntire(text)?.let {
            return "من ${digits(it.groupValues[1])}"
        }
        Regex("""^To (\d+)$""").matchEntire(text)?.let {
            return "إلى ${digits(it.groupValues[1])}"
        }
        Regex("""^(\d{4})s$""").matchEntire(text)?.let {
            return "عقد ${digits(it.groupValues[1])}"
        }
        Regex("""^(\d{4})–(\d{4})$""").matchEntire(text)?.let {
            return "${digits(it.groupValues[1])}–${digits(it.groupValues[2])}"
        }
        // Player gesture hints with values.
        Regex("""^Skipped (\d+)s$""").matchEntire(text)?.let {
            return "تم تخطي ${digits(it.groupValues[1])} ث"
        }
        Regex("""^Sleep in (\d+)m$""").matchEntire(text)?.let {
            return "النوم خلال ${digits(it.groupValues[1])} د"
        }
        Regex("""^Quality: (.+)$""").matchEntire(text)?.let {
            return "الجودة: ${isolate(it.groupValues[1])}"
        }
        Regex("""^Audio delay (.+)$""").matchEntire(text)?.let {
            return "تأخير الصوت ${it.groupValues[1]}"
        }
        Regex("""^Brightness (\d+)%$""").matchEntire(text)?.let {
            return "السطوع ${digits(it.groupValues[1])}٪"
        }
        Regex("""^Volume (\d+)%$""").matchEntire(text)?.let {
            return "الصوت ${digits(it.groupValues[1])}٪"
        }
        // Player errors (PlaybackRecovery headlines + suffixes).
        // Detail suffix is sanitized upstream; carried isolated.
        run {
            val detailAt = text.indexOf("\nDetail: ")
            val main = if (detailAt >= 0) text.substring(0, detailAt) else text
            val detail = if (detailAt >= 0) text.substring(detailAt + 9) else ""
            val tried = Regex("""^(.*) Automatic recovery tried (\d+) fix(?:es)?\.$""")
                .matchEntire(main)
            val head = tried?.groupValues?.get(1) ?: main
            val ar = when {
                head == "This downloaded file couldn't be played. " +
                    "It may be incomplete — delete it and download again." ->
                    "تعذّر تشغيل هذا الملف المنزّل. قد يكون غير مكتمل — احذفه ونزّله مجددًا."
                Regex("""^The server refused this stream \(HTTP (\d+)\)\. Your account may have reached its connection limit, or the login expired — close other streams/devices, then Retry\.$""").matches(head) ->
                    "رفض الخادم هذا البث (HTTP ${digits(Regex("""HTTP (\d+)""").find(head)?.groupValues?.getOrNull(1).orEmpty())}). قد يكون حسابك بلغ حد الاتصال أو انتهى تسجيل الدخول — أغلق البثوث/الأجهزة الأخرى ثم أعد المحاولة."
                head == "The server says this stream doesn't exist " +
                    "(HTTP 404). It may have been removed or moved." ->
                    "يقول الخادم إن هذا البث غير موجود (HTTP ٤٠٤). قد يكون حُذف أو نُقل."
                head == "The server is rate-limiting this account " +
                    "(HTTP 429). Wait a moment, then Retry." ->
                    "الخادم يحدّ من طلبات هذا الحساب (HTTP ٤٢٩). انتظر قليلًا ثم أعد المحاولة."
                Regex("""^The server failed while serving this stream \(HTTP (\d+)\)\. Try again shortly\.$""").matches(head) ->
                    "فشل الخادم أثناء تقديم هذا البث (HTTP ${digits(Regex("""HTTP (\d+)""").find(head)?.groupValues?.getOrNull(1).orEmpty())}). حاول مجددًا بعد قليل."
                Regex("""^The server answered HTTP (\d+) for this stream\.$""").matches(head) ->
                    "رد الخادم بـ HTTP ${digits(Regex("""HTTP (\d+)""").find(head)?.groupValues?.getOrNull(1).orEmpty())} لهذا البث."
                head == "Couldn't reach the server — its address didn't " +
                    "resolve. Check your connection/DNS, then Retry." ->
                    "تعذّر الوصول إلى الخادم — لم يُحلّ عنوانه. تحقق من اتصالك/DNS ثم أعد المحاولة."
                head == "The server took too long to respond. " +
                    "Check your connection, then Retry." ->
                    "استغرق الخادم وقتًا طويلًا للرد. تحقق من اتصالك ثم أعد المحاولة."
                head == "Secure connection to the server failed " +
                    "(certificate problem on the server side)." ->
                    "فشل الاتصال الآمن بالخادم (مشكلة شهادة من جهة الخادم)."
                head == "This device's decoder can't play this stream's " +
                    "video/audio codec." ->
                    "مفكك هذا الجهاز لا يستطيع تشغيل ترميز فيديو/صوت هذا البث."
                head == "This stream's container/format isn't supported " +
                    "by the player." ->
                    "حاوية/صيغة هذا البث غير مدعومة في المشغّل."
                head == "This live stream fell too far behind the live " +
                    "edge. Retry to rejoin live." ->
                    "تأخر هذا البث المباشر كثيرًا عن الحافة الحية. أعد المحاولة للانضمام مجددًا."
                head == "Network connection to the server failed. " +
                    "Check your connection, then Retry." ->
                    "فشل اتصال الشبكة بالخادم. تحقق من اتصالك ثم أعد المحاولة."
                head == "The server refused this stream (bad HTTP status). " +
                    "Your account may have reached its connection limit." ->
                    "رفض الخادم هذا البث (حالة HTTP سيئة). قد يكون حسابك بلغ حد الاتصال."
                head == "The server says this stream doesn't exist." ->
                    "يقول الخادم إن هذا البث غير موجود."
                head == "Playback failed. The stream may be offline, or " +
                    "your account may have reached its connection " +
                    "limit (close other streams/devices, then Retry)." ->
                    "فشل التشغيل. قد يكون البث غير متصل، أو بلغ حسابك حد الاتصال (أغلق البثوث/الأجهزة الأخرى ثم أعد المحاولة)."
                else -> null
            }
            if (ar != null) {
                return ar +
                    if (tried != null) {
                        " حاولت الاستعادة التلقائية ${digits(tried.groupValues[2])} إصلاح."
                    } else {
                        ""
                    } +
                    if (detail.isNotBlank()) "\nالتفاصيل: ${isolate(detail)}" else ""
            }
        }
        Regex("""^This stream stalled — no playable data for (\d+)s(?: after (\d+) automatic fix(?:es)?)?\. The server may be overloaded, or your account may have reached its connection limit\.$""")
            .matchEntire(text)?.let {
                val g = it.groupValues
                return "توقف هذا البث — لا بيانات قابلة للتشغيل منذ ${digits(g[1])} ث" +
                    if (g[2].isNotEmpty()) " بعد ${digits(g[2])} إصلاح تلقائي" else "" +
                    ". قد يكون الخادم مثقلًا، أو بلغ حسابك حد الاتصال."
            }
        // Catalog status pill.
        Regex("""^Updated (.+) · Next (.+)$""").matchEntire(text)?.let {
            return "تم التحديث ${it.groupValues[1]} · التالي ${it.groupValues[2]}"
        }
        Regex("""^Updated (.+) · Manual only$""").matchEntire(text)?.let {
            return "تم التحديث ${it.groupValues[1]} · يدوي فقط"
        }
        // Cache breakdown segments.
        Regex(
            """^Catalog (.+) · Posters (.+) · Trailers (.+) · """ +
                """Playback (.+) · Subtitles (.+?)(?: · Other (.+))?$""",
        ).matchEntire(text)?.let {
            val g = it.groupValues
            return "الكتالوج ${g[1]} · الملصقات ${g[2]} · " +
                "المقاطع ${g[3]} · التشغيل ${g[4]} · الترجمة ${g[5]}" +
                if (g[6].isNotEmpty()) " · أخرى ${g[6]}" else ""
        }
        // Library clear buttons with counts.
        Regex("""^(History|Favorites|Continue) \((\d+)\)$""")
            .matchEntire(text)?.let {
                return "${MAP[it.groupValues[1]]} " +
                    "(${digits(it.groupValues[2])})"
            }
        Regex("""^Update available: v(.+)$""").matchEntire(text)?.let {
            return "يتوفر تحديث: v${it.groupValues[1]}"
        }
        // Download storage summary / orphans / freed toast.
        Regex("""^(\d+) downloads? · (.+) free$""").matchEntire(text)?.let {
            return "${downloads(it.groupValues[1].toInt())} · " +
                "${it.groupValues[2]} متاحة"
        }
        Regex("""^(\d+) orphaned files? · (.+)$""").matchEntire(text)?.let {
            val n = it.groupValues[1].toInt()
            val files = counted(
                n, "file", "لا ملفات", "ملف يتيم واحد", "ملفان يتيمان",
                "ملفات يتيمة", "ملفًا يتيمًا", "ملف يتيم",
            )
            return "$files · ${it.groupValues[2]}"
        }
        Regex("""^Freed (.+)$""").matchEntire(text)?.let {
            return "تم تحرير ${it.groupValues[1]}"
        }
        Regex("""^(.+) used$""").matchEntire(text)?.let {
            if (it.groupValues[1].last().isDigit() ||
                it.groupValues[1].endsWith("B")
            ) return "${it.groupValues[1]} مستخدمة"
        }
        Regex("""^(.+) total$""").matchEntire(text)?.let {
            if (it.groupValues[1].endsWith("B")) {
                return "${it.groupValues[1]} إجمالًا"
            }
        }
        // Download schedule window.
        Regex("""^Window (\S+)–(\S+)( \(all day\))?$""")
            .matchEntire(text)?.let {
                return "النافذة ${it.groupValues[1]}–${it.groupValues[2]}" +
                    if (it.groupValues[3].isNotEmpty()) " (طوال اليوم)" else ""
            }
        Regex("""^Fallback skip: (\d+)s$""").matchEntire(text)?.let {
            return "تخطٍّ احتياطي: ${seconds(it.groupValues[1].toInt())}"
        }
        Regex("""^Size: (\d+)sp$""").matchEntire(text)?.let {
            return "الحجم: ${it.groupValues[1]}sp"
        }
        Regex(
            """^Now running at ([\d.]+)Hz · panel max ([\d.]+)Hz """ +
                """at this resolution( \(device may cap it in """ +
                """display settings\))?$""",
        ).matchEntire(text)?.let {
            return "يعمل الآن بمعدل ${it.groupValues[1]} هرتز · " +
                "أقصى حد للشاشة ${it.groupValues[2]} هرتز عند هذه الدقة" +
                if (it.groupValues[3].isNotEmpty()) {
                    " (قد يحدّ الجهاز منه في إعدادات الشاشة)"
                } else ""
        }
        // Sync summary / relative time.
        Regex("""^On • Synced (.+)$""").matchEntire(text)?.let {
            return "مفعّلة • آخر مزامنة ${t(it.groupValues[1])}"
        }
        Regex("""^(\d+)m ago$""").matchEntire(text)?.let {
            return "قبل ${minutes(it.groupValues[1].toInt())}"
        }
        Regex("""^(\d+)h ago$""").matchEntire(text)?.let {
            val n = it.groupValues[1].toInt()
            val hours = when {
                n == 1 -> "ساعة واحدة"
                n == 2 -> "ساعتان"
                n % 100 in 3..10 -> "${digits(n)} ساعات"
                else -> "${digits(n)} ساعة"
            }
            return "قبل $hours"
        }
        Regex("""^(.+) · This phone$""").matchEntire(text)?.let {
            return "${t(it.groupValues[1])} · هذا الهاتف"
        }
        Regex("""^(\d+[mh] ago|Just now|Never|Syncing…) · (.+)$""")
            .matchEntire(text)?.let {
                return "${t(it.groupValues[1])} · ${it.groupValues[2]}"
            }
        // Profiles subtitle: name + maturity / connected.
        Regex("""^(.+) • (Kids|Teen|Adult|Connected)$""")
            .matchEntire(text)?.let {
                return "${it.groupValues[1]} • ${MAP[it.groupValues[2]]}"
            }
        // Backup import toast / preview lines.
        Regex(
            """^Backup imported(?: \((\d+) profile\(s\) added\))?""" +
                """(\. Passwords restored\.|\. Re-enter profile """ +
                """passwords to use them\.)?$""",
        ).matchEntire(text)?.let {
            val added = it.groupValues[1]
            val tail = when (it.groupValues[2]) {
                ". Passwords restored." -> ". تمت استعادة كلمات المرور."
                ". Re-enter profile passwords to use them." ->
                    ". أعد إدخال كلمات مرور الملفات لاستخدامها."
                else -> ""
            }
            return "تم استيراد النسخة" +
                (if (added.isNotEmpty()) {
                    " (أُضيف ${profiles(added.toInt())})"
                } else "") + tail
        }
        Regex("""^Profiles: (.+)$""").matchEntire(text)?.let {
            return "الملفات: ${it.groupValues[1]}"
        }
        Regex("""^Exported (.+?)(?: · Streamora (.+))?$""")
            .matchEntire(text)?.let {
                return "تم التصدير ${it.groupValues[1]}" +
                    if (it.groupValues[2].isNotEmpty()) {
                        " · Streamora ${it.groupValues[2]}"
                    } else ""
            }
        Regex("""^• (.+)$""").matchEntire(text)?.let {
            val inner = t(it.groupValues[1])
            if (inner != it.groupValues[1]) return "• $inner"
        }
        // Server health result.
        Regex(
            """^Server responded in (\d+) ms""" +
                """(?: · Status: ([^·]+))?""" +
                """(?: · Connections: (\d+)/(\d+))?$""",
        ).matchEntire(text)?.let {
            val g = it.groupValues
            return "استجاب الخادم خلال ${digits(g[1])} مللي ثانية" +
                (if (g[2].isNotBlank()) {
                    " · الحالة: ${MAP[g[2].trim()] ?: g[2].trim()}"
                } else "") +
                (if (g[3].isNotEmpty()) {
                    " · الاتصالات: ${digits(g[3])}/${digits(g[4])}"
                } else "")
        }
        // Toasts / descriptions carrying user content.
        Regex("""^Reminder set for (.+)$""").matchEntire(text)?.let {
            return "تم تعيين تذكير لـ ${it.groupValues[1]}"
        }
        Regex("""^Deleted (\d+) downloads?$""").matchEntire(text)?.let {
            return "تم حذف ${downloads(it.groupValues[1].toInt())}"
        }
        Regex("""^Stopped (\d+) downloads?$""").matchEntire(text)?.let {
            return "تم إيقاف ${downloads(it.groupValues[1].toInt())}"
        }
        Regex("""^Downloads will save to (.+)$""").matchEntire(text)?.let {
            return if (it.groupValues[1] == "the chosen folder") {
                "ستحفظ التنزيلات في المجلد المختار"
            } else {
                "ستحفظ التنزيلات في ${it.groupValues[1]}"
            }
        }
        Regex(
            """^Quality, currently (.+), (\d+) copies\. Tap to change$""",
        ).matchEntire(text)?.let {
            return "الجودة، حاليًا ${it.groupValues[1]}، " +
                "${copies(it.groupValues[2].toInt())}. اضغط للتغيير"
        }
        Regex("""^(\d+) versions of (.+)$""").matchEntire(text)?.let {
            val n = it.groupValues[1].toInt()
            val versions = counted(
                n, "version", "لا إصدارات", "إصدار واحد", "إصداران",
                "إصدارات", "إصدارًا", "إصدار",
            )
            return "$versions من ${it.groupValues[2]}"
        }
        Regex("""^Catch-up for (.+)$""").matchEntire(text)?.let {
            return "إعادة ${isolate(it.groupValues[1])}"
        }
        Regex("""^Remove (.+) from recent searches$""")
            .matchEntire(text)?.let {
                return "إزالة ${isolate(it.groupValues[1])} من عمليات البحث الأخيرة"
            }
        Regex("""^Rank (\d+) in Top 10 today$""").matchEntire(text)?.let {
            return "المركز ${digits(it.groupValues[1])} في أفضل ١٠ اليوم"
        }
        Regex("""^Avatar (.+)$""").matchEntire(text)?.let {
            return "الصورة ${digits(it.groupValues[1])}"
        }
        Regex("""^Play (.+)$""").matchEntire(text)?.let {
            return "تشغيل ${isolate(it.groupValues[1])}"
        }
        Regex("""^Resume (.+)$""").matchEntire(text)?.let {
            return "استئناف ${isolate(it.groupValues[1])}"
        }
        Regex("""^(.+) starts in 5 minutes$""").matchEntire(text)?.let {
            return "${isolate(it.groupValues[1])} يبدأ خلال ٥ دقائق"
        }
        Regex("""^Next episode in (\d+)…$""").matchEntire(text)?.let {
            return "الحلقة التالية خلال ${digits(it.groupValues[1])}…"
        }
        // Generic counted nouns.
        Regex(
            """^(\d+) (downloads?|episodes?|seasons?|channels?|""" +
                """titles?|profiles?|minutes?|seconds?|copies|copy|""" +
                """versions?|groups?|reminders?|files?)$""",
        ).matchEntire(text)?.let {
            val n = it.groupValues[1].toInt()
            return when (it.groupValues[2].trimEnd('s')) {
                "download" -> downloads(n)
                "episode" -> episodes(n)
                "minute" -> minutes(n)
                "second" -> seconds(n)
                "profile" -> profiles(n)
                "copie", "copy" -> copies(n)
                "season" -> counted(
                    n, "season", "لا مواسم", "موسم واحد", "موسمان",
                    "مواسم", "موسمًا", "موسم",
                )
                "channel" -> counted(
                    n, "channel", "لا قنوات", "قناة واحدة", "قناتان",
                    "قنوات", "قناةً", "قناة",
                )
                "title" -> counted(
                    n, "title", "لا عناوين", "عنوان واحد", "عنوانان",
                    "عناوين", "عنوانًا", "عنوان",
                )
                "version" -> counted(
                    n, "version", "لا إصدارات", "إصدار واحد", "إصداران",
                    "إصدارات", "إصدارًا", "إصدار",
                )
                "group" -> counted(
                    n, "group", "لا مجموعات", "مجموعة واحدة", "مجموعتان",
                    "مجموعات", "مجموعةً", "مجموعة",
                )
                "reminder" -> counted(
                    n, "reminder", "لا تذكيرات", "تذكير واحد", "تذكيران",
                    "تذكيرات", "تذكيرًا", "تذكير",
                )
                else -> counted(
                    n, "file", "لا ملفات", "ملف واحد", "ملفان",
                    "ملفات", "ملفًا", "ملف",
                )
            }
        }
        Regex("""^Expires today$""").matchEntire(text)?.let {
            return "ينتهي اليوم"
        }
        Regex("""^Expires • (\d+)d$""").matchEntire(text)?.let {
            val n = it.groupValues[1].toInt()
            return "ينتهي خلال " + counted(
                n, "day", "لا أيام", "يوم واحد", "يومان",
                "أيام", "يومًا", "يوم",
            )
        }
        Regex("""^(\d+) days left$""").matchEntire(text)?.let {
            val n = it.groupValues[1].toInt()
            return "تبقّى " + counted(
                n, "day", "لا أيام", "يوم واحد", "يومان",
                "أيام", "يومًا", "يوم",
            )
        }
        Regex("""^Expires: (.+)$""").matchEntire(text)?.let {
            return "ينتهي: ${it.groupValues[1]}"
        }
        Regex("""^Downloading update… (\d+)%$""").matchEntire(text)?.let {
            return "جارٍ تنزيل التحديث… ${digits(it.groupValues[1])}٪"
        }
        Regex("""^Installing update… (\d+)%$""").matchEntire(text)?.let {
            return "جارٍ تثبيت التحديث… ${digits(it.groupValues[1])}٪"
        }
        Regex("""^No official trailer found for (.+)\.$""")
            .matchEntire(text)?.let {
                return "لم يتم العثور على مقطع رسمي لـ ${it.groupValues[1]}."
            }
        Regex("""^Too many wrong PINs\. Try again in (\d+)s\.$""")
            .matchEntire(text)?.let {
                return "محاولات خاطئة كثيرة. حاول مجددًا خلال " +
                    seconds(it.groupValues[1].toInt()) + "."
            }
        Regex("""^Too many wrong PINs\. Try again in (\d+) min\.$""")
            .matchEntire(text)?.let {
                return "محاولات خاطئة كثيرة. حاول مجددًا خلال " +
                    minutes(it.groupValues[1].toInt()) + "."
            }
        Regex("""^Season (\d+)$""").matchEntire(text)?.let {
            return "الموسم ${digits(it.groupValues[1])}"
        }
        Regex("""^Episode (\d+)$""").matchEntire(text)?.let {
            return "الحلقة ${digits(it.groupValues[1])}"
        }
        // ---- v229 slice 8: interpolated dialog/empty/
        // notification/TalkBack frames (user content kept) ----
        Regex("""^Clear (.+)\?$""").matchEntire(text)?.let {
            return "مسح ${t(it.groupValues[1])}؟"
        }
        Regex("""^Delete (.+)\?$""").matchEntire(text)?.let {
            return "حذف ${isolate(it.groupValues[1])}؟"
        }
        Regex("""^Who's watching\? • (.+)$""").matchEntire(text)?.let {
            return "من يشاهد؟ • ${isolate(it.groupValues[1])}"
        }
        Regex("""^No programmes match "(.+)" in the loaded guide\.$""")
            .matchEntire(text)?.let {
                return "لا توجد برامج مطابقة لـ «${it.groupValues[1]}» " +
                    "في الدليل المحمّل."
            }
        Regex("""^No titles found for (.+) yet\.$""")
            .matchEntire(text)?.let {
                return "لا توجد عناوين لـ ${it.groupValues[1]} بعد."
            }
        Regex("""^Nothing in "(.+)" yet\.$""").matchEntire(text)?.let {
            return "لا شيء في «${it.groupValues[1]}» بعد."
        }
        Regex("""^"(.+)" will be deleted from this device and its space freed\.$""")
            .matchEntire(text)?.let {
                return "سيُحذف «${it.groupValues[1]}» من هذا الجهاز " +
                    "وتُحرّر مساحته."
            }
        Regex("""^"(.+)" and its saved login will be removed\.$""")
            .matchEntire(text)?.let {
                return "ستُزال «${it.groupValues[1]}» وبيانات دخوله المحفوظة."
            }
        Regex(
            """^This permanently deletes (.+) from this device and """ +
                """frees the space\. Active downloads are stopped """ +
                """first\. This can't be undone\.$""",
        ).matchEntire(text)?.let {
            return "يحذف هذا ${t(it.groupValues[1])} نهائيًا من هذا " +
                "الجهاز ويحرّر المساحة. تُوقف التنزيلات النشطة أولًا. " +
                "لا يمكن التراجع عن هذا."
        }
        Regex(
            """^This stops (.+), including episodes still waiting """ +
                """in the queue\. Completed downloads stay, and """ +
                """stopped ones keep their progress — tap Retry to """ +
                """resume\.$""",
        ).matchEntire(text)?.let {
            return "يوقف هذا ${t(it.groupValues[1])}، بما فيها الحلقات " +
                "المنتظرة في القائمة. تبقى التنزيلات المكتملة، " +
                "والموقوفة تحتفظ بتقدمها — اضغط إعادة المحاولة " +
                "للاستئناف."
        }
        Regex("""^Downloading (\d+) episodes one at a time$""")
            .matchEntire(text)?.let {
                return "جارٍ تنزيل ${episodes(it.groupValues[1].toInt())} واحدة تلو الأخرى"
            }
        Regex("""^Removed (\d+) old recordings?$""")
            .matchEntire(text)?.let {
                return "تمت إزالة ${digits(it.groupValues[1])} من التسجيلات القديمة"
            }
        Regex("""^(.+) user agent saved$""").matchEntire(text)?.let {
            return "تم حفظ وكيل المستخدم ${isolate(it.groupValues[1])}"
        }
        Regex("""^Recording (.+)$""").matchEntire(text)?.let {
            return "تسجيل ${isolate(it.groupValues[1])}"
        }
        Regex("""^(\d+) MB recorded$""").matchEntire(text)?.let {
            return "${digits(it.groupValues[1])} MB تم تسجيلها"
        }
        Regex("""^Downloading… (\d+)%$""").matchEntire(text)?.let {
            return "جارٍ التنزيل… ${digits(it.groupValues[1])}٪"
        }
        Regex("""^Loading… (\d+)%$""").matchEntire(text)?.let {
            return "جارٍ التحميل… ${digits(it.groupValues[1])}٪"
        }
        Regex("""^Downloading catalog… (\d+)%$""")
            .matchEntire(text)?.let {
                return "جارٍ تنزيل الكتالوج… " +
                    "${digits(it.groupValues[1])}٪"
            }
        // Guide / live-panel programme lines (Phase 7).
        Regex("""^Now: (.+)$""").matchEntire(text)?.let {
            return "الآن: ${isolate(it.groupValues[1])}"
        }
        Regex("""^Next: (.+)$""").matchEntire(text)?.let {
            return "التالي: ${isolate(it.groupValues[1])}"
        }
        Regex("""^On now: (.+) · (.+)$""")
            .matchEntire(text)?.let {
                return "يُعرض الآن: " +
                    "${isolate(it.groupValues[1])} · " +
                    digits(it.groupValues[2])
            }
        Regex("""^Catch-up · last (\d+) days?$""")
            .matchEntire(text)?.let {
                val n = it.groupValues[1].toInt()
                return "الإعادة · آخر " + counted(
                    n, "day", "لا أيام", "يوم واحد", "يومان",
                    "أيام", "يومًا", "يوم",
                )
            }
        Regex("""^Downloading (\d+)%$""").matchEntire(text)?.let {
            return "جارٍ التنزيل ${digits(it.groupValues[1])}٪"
        }
        Regex("""^Casting to (.+)$""").matchEntire(text)?.let {
            return "البث إلى ${isolate(it.groupValues[1])}"
        }
        Regex("""^Remove (.+) from favorites$""").matchEntire(text)?.let {
            return "إزالة ${isolate(it.groupValues[1])} من المفضلة"
        }
        Regex("""^Add (.+) to favorites$""").matchEntire(text)?.let {
            return "إضافة ${isolate(it.groupValues[1])} إلى المفضلة"
        }
        Regex("""^(Collapse|Expand) (.+)$""").matchEntire(text)?.let {
            val verb = if (it.groupValues[1] == "Collapse") "طي" else "توسيع"
            return "$verb ${t(it.groupValues[2])}"
        }
        Regex("""^Members: (.+)$""").matchEntire(text)?.let {
            return "الأعضاء: ${it.groupValues[1]}"
        }

        Regex("""^all (\d+) downloads?$""").matchEntire(text)?.let {
            return "كل ${downloads(it.groupValues[1].toInt())}"
        }
        Regex("""^all (\d+) downloaded episodes?$""")
            .matchEntire(text)?.let {
                return "كل ${episodes(it.groupValues[1].toInt())} المنزّلة"
            }
        Regex("""^(\d+) episode downloads?$""").matchEntire(text)?.let {
            return "تنزيلات ${episodes(it.groupValues[1].toInt())}"
        }

        Regex("""^Waiting for the download schedule \((.+)\)\.$""")
            .matchEntire(text)?.let {
                return "بانتظار جدولة التنزيلات (${it.groupValues[1]})."
            }
        Regex("""^Saved to (.+)\.$""").matchEntire(text)?.let {
            val where = if (it.groupValues[1] == "your download folder") {
                "مجلد التنزيلات"
            } else {
                it.groupValues[1]
            }
            return "تم الحفظ في $where."
        }

        Regex("""^Sending to (.+)…$""").matchEntire(text)?.let {
            return "جارٍ الإرسال إلى ${it.groupValues[1]}…"
        }

        Regex("""^Update server error \((\d+)\) — try again later$""")
            .matchEntire(text)?.let {
                return "خطأ في خادم التحديثات (" +
                    digits(it.groupValues[1]) + ") — حاول لاحقًا"
            }

        Regex("""^GitHub rate limit — try again in ~(\d+) min$""")
            .matchEntire(text)?.let {
                return "حد GitHub — حاول مجددًا خلال ~" +
                    minutes(it.groupValues[1].toInt())
            }

        Regex("""^Connections: (\d+) / (\d+)$""").matchEntire(text)?.let {
            return "الاتصالات: ${digits(it.groupValues[1])} / " +
                digits(it.groupValues[2])
        }
        Regex("""^Skip intro \+(\d+)s$""").matchEntire(text)?.let {
            return "تخطي المقدمة +${seconds(it.groupValues[1].toInt())}"
        }
        Regex("""^Size (\d+)sp$""").matchEntire(text)?.let {
            return "الحجم ${it.groupValues[1]}sp"
        }
        // Audit2 #44: update-dialog missed-versions line was
        // hardcoded English.
        Regex("""^Includes (\d+) updates you missed$""")
            .matchEntire(text)?.let {
                val n = it.groupValues[1].toInt()
                return "يشمل " + counted(
                    n, "update", "لا تحديثات", "تحديثًا واحدًا",
                    "تحديثين", "تحديثات", "تحديثًا", "تحديث",
                ) + " فاتتك"
            }
        Regex("""^Move (.+) (up|down)$""").matchEntire(text)?.let {
            val dir = if (it.groupValues[2] == "up") {
                "لأعلى"
            } else {
                "لأسفل"
            }
            return "نقل ${isolate(it.groupValues[1])} $dir"
        }
        return null
    }
}
