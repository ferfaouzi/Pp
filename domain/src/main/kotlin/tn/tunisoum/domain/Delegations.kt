package tn.tunisoum.domain

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Position approchée : le centre d'une délégation ou d'un gouvernorat, jamais l'adresse d'une personne. */
data class GeoPoint(val lat: Double, val lon: Double) {
    fun kmTo(o: GeoPoint): Double {
        val a = Math.toRadians(lat); val b = Math.toRadians(o.lat)
        val h = sq(sin((b - a) / 2)) + cos(a) * cos(b) * sq(sin(Math.toRadians(o.lon - lon) / 2))
        return 2 * 6371.0 * asin(sqrt(h.coerceAtMost(1.0)))
    }
    /** Environ un kilomètre : assez pour trier, trop peu pour localiser quelqu'un. */
    fun rounded() = GeoPoint(Math.round(lat * 100) / 100.0, Math.round(lon * 100) / 100.0)
    val inTunisia get() = lat in 30.0..38.0 && lon in 7.0..12.0
    private fun sq(v: Double) = v * v
}

/** [id] : code de l'Institut national de la statistique. */
data class Delegation(val id: String, val governorate: String, val fr: String, val ar: String, val center: GeoPoint) {
    fun name(lang: String) = if (lang == "ar") ar else fr
    val all get() = "$fr $ar"
}

/**
 * Les 279 délégations de Tunisie. Données © les contributeurs d'OpenStreetMap, licence ODbL 1.0,
 * extraites du paquet npm map-tunisia 1.4.0 (tools/build_delegations.py). Cette liste reste sous ODbL.
 */
object Delegations {
    val all: List<Delegation> by lazy { DATA.trim().lines().map { l -> val p = l.trim().split('|'); Delegation(p[0], p[1], p[2], p[3], GeoPoint(p[4].toDouble(), p[5].toDouble())) } }
    private val byId by lazy { all.associateBy { it.id } }
    private val byGovernorate by lazy { all.groupBy { it.governorate } }
    fun find(id: String?) = byId[id]
    fun of(governorate: String?) = byGovernorate[governorate].orEmpty()
    fun name(id: String, lang: String) = find(id)?.name(lang).orEmpty()
    fun center(governorate: String, delegation: String): GeoPoint? = find(delegation)?.center ?: governorateCenter(governorate)
    fun governorateCenter(id: String): GeoPoint? = of(id).takeIf { it.isNotEmpty() }?.let { l -> GeoPoint(l.sumOf { it.center.lat } / l.size, l.sumOf { it.center.lon } / l.size) }

    private const val DATA = """
1151|tunis|Carthage|قرطاج|36.8596|10.3269
1152|tunis|Médina|المدينة|36.7990|10.1692
1153|tunis|Bab Bhar|باب بحر|36.7959|10.2002
1154|tunis|Bab Souika|باب سويقة|36.8043|10.1570
1155|tunis|El Omrane|العمران|36.8207|10.1557
1156|tunis|El Omrane Supérieur|العمران الأعلى|36.8403|10.1262
1157|tunis|Ettahrir|التحرير|36.8237|10.1288
1158|tunis|El Menzah|المنزه|36.8417|10.1473
1159|tunis|Cité El Khadra|حي الخضراء|36.8277|10.2274
1160|tunis|Le Bardo|باردو|36.8096|10.1318
1161|tunis|Essijoumi|السيجومي|36.7764|10.1587
1162|tunis|Ezzouhour|الزهور|36.7926|10.1381
1163|tunis|El Hrairia|الحرائرية|36.7800|10.0381
1164|tunis|Sidi Hassine|سيدي حسين|36.7466|10.1021
1165|tunis|El Ouardia|الوردية|36.7687|10.1831
1166|tunis|El Kabaria|الكبارية|36.7444|10.1796
1167|tunis|Sidi El Béchir|سيدي البشير|36.7817|10.1748
1168|tunis|Djebel Jelloud|جبل الجلود|36.7711|10.2020
1169|tunis|La Goulette|حلق الوادي|36.8279|10.2829
1170|tunis|Le Kram|الكرم|36.8536|10.2944
1171|tunis|La Marsa|المرسى|36.8821|10.3034
1251|ariana|Ariana Ville|أريانة المدينة|36.8655|10.1655
1252|ariana|Soukra|سكرة|36.8963|10.2434
1253|ariana|Raoued|رواد|36.9226|10.1605
1254|ariana|Kalaat El Andalous|قلعة الأندلس|37.0127|10.1303
1255|ariana|Sidi Thabet|سيدي ثابت|36.9064|10.0650
1256|ariana|Cité Ettadhamen|حي التضامن|36.8368|10.1033
1257|ariana|Mnihla|منيهلة|36.8641|10.1142
1351|ben_arous|Ben Arous|بن عروس|36.7530|10.2287
1352|ben_arous|La Nouvelle Médina|المدينة الجديدة|36.7373|10.2431
1353|ben_arous|El Mourouj|المروج|36.7165|10.2187
1354|ben_arous|Hammam Lif|حمام الأنف|36.7195|10.3352
1355|ben_arous|Hammam Chott|حمام الشط|36.7023|10.3801
1356|ben_arous|Bou Mhel El Bassatine|بومهل البساتين|36.7209|10.2986
1357|ben_arous|Ezzahra|الزهراء|36.7468|10.2999
1358|ben_arous|Radès|رادس|36.7653|10.2782
1359|ben_arous|Megrine|مقرين|36.7817|10.2360
1360|ben_arous|Mohamedia|المحمدية|36.6304|10.0906
1361|ben_arous|Fouchana|فوشانة|36.7013|10.1773
1362|ben_arous|Mornag|مرناق|36.5836|10.2426
1451|manouba|Manouba|منوبة|36.8090|10.0835
1452|manouba|Douar Hicher|دوار هيشر|36.8320|10.0809
1453|manouba|Oued Ellil|وادي الليل|36.8238|10.0139
1454|manouba|Mornaguia|المرناقية|36.7061|9.9833
1455|manouba|Borj El Amri|برج العامري|36.6566|9.8612
1456|manouba|Djedaïda|الجديدة|36.8750|9.9266
1457|manouba|Tebourba|طبربة|36.8698|9.8098
1458|manouba|El Battane|البطان|36.7764|9.7604
1551|nabeul|Nabeul|نابل|36.4725|10.6861
1552|nabeul|Dar Chaabane El Fehri|دار شعبان الفهري|36.5110|10.7165
1553|nabeul|Beni Khiar|بني خيار|36.5426|10.7661
1554|nabeul|Korba|قربة|36.6374|10.8017
1555|nabeul|Menzel Temime|منزل تميم|36.7944|10.9337
1556|nabeul|El Mida|الميدة|36.7272|10.8369
1557|nabeul|Kélibia|قليبية|36.9107|10.9970
1558|nabeul|Hammam El Ghezaz|حمام الغزاز|36.9489|11.0666
1559|nabeul|El Haouaria|الهوارية|36.9096|10.8582
1560|nabeul|Takelsa|تاكلسة|36.8125|10.6740
1561|nabeul|Soliman|سليمان|36.7074|10.5040
1562|nabeul|Menzel Bouzelfa|منزل بوزلفة|36.7104|10.7304
1563|nabeul|Beni Khalled|بني خلاد|36.6313|10.6078
1564|nabeul|Grombalia|قرمبالية|36.5983|10.4515
1565|nabeul|Bou Argoub|بو عرقوب|36.5310|10.5762
1566|nabeul|Hammamet|الحمامات|36.4323|10.4525
1651|zaghouan|Zaghouan|زغوان|36.4425|10.1878
1652|zaghouan|Zriba|الزريبة|36.3032|10.2845
1653|zaghouan|Bir Mcherga|بئر مشارقة|36.5402|10.0150
1654|zaghouan|El Fahs|الفحص|36.3045|9.8710
1655|zaghouan|Ennadhour|الناظور|36.1116|9.9488
1656|zaghouan|Saouaf|صواف|36.2148|10.1770
1751|bizerte|Bizerte Nord|بنزرت الشمالية|37.3101|9.8394
1752|bizerte|Jarzouna|جرزونة|37.2554|9.8876
1753|bizerte|Bizerte Sud|بنزرت الجنوبية|37.2439|9.6739
1754|bizerte|Sejnane|سجنان|37.1235|9.2596
1755|bizerte|Joumine|جومين|36.8610|9.4667
1756|bizerte|Mateur|ماطر|36.9876|9.6754
1757|bizerte|Ghezala|غزالة|37.0958|9.5005
1758|bizerte|Menzel Bourguiba|منزل بورقيبة|37.0960|9.8315
1759|bizerte|Tinja|تينجة|37.1358|9.6938
1760|bizerte|Utique|أوتيك|37.0211|9.9467
1761|bizerte|Ghar El Melh|غار الملح|37.1656|10.0926
1762|bizerte|Menzel Jemil|منزل جميل|37.2219|9.9691
1763|bizerte|El Alia|العالية|37.1577|9.9981
1764|bizerte|Ras Jebel|رأس الجبل|37.2381|10.0531
2151|beja|Béja Nord|باجة الشمالية|36.8121|9.2498
2152|beja|Béja Sud|باجة الجنوبية|36.6393|9.1713
2153|beja|Amdoun|عمدون|36.8091|9.0186
2154|beja|Nefza|نفزة|36.9802|9.0424
2155|beja|Teboursouk|تبرسق|36.4525|9.2436
2156|beja|Tibar|تيبار|36.4942|9.0998
2157|beja|Testour|تستور|36.5844|9.4362
2158|beja|Goubellat|قبلاط|36.5394|9.7033
2159|beja|Medjez El Bab|مجاز الباب|36.6915|9.6096
2251|jendouba|Jendouba Sud|جندوبة الجنوبية|36.4740|8.8382
2252|jendouba|Jendouba Nord|جندوبة الشمالية|36.5184|8.7057
2253|jendouba|Bousalem|بوسالم|36.5468|8.9817
2254|jendouba|Tabarka|طبرقة|36.9223|8.8578
2255|jendouba|Aïn Draham|عين دراهم|36.7799|8.8058
2256|jendouba|Fernana|فرنانة|36.6521|8.7102
2257|jendouba|Ghardimaou|غار الدماء|36.5123|8.3890
2258|jendouba|Oued Meliz|وادي مليز|36.4441|8.5573
2259|jendouba|Balta Bouawene|بلطة بوعوان|36.7007|8.9479
2351|kef|Kef Ouest|الكاف الغربية|36.1518|8.6352
2352|kef|Kef Est|الكاف الشرقية|36.1938|8.9452
2353|kef|Nebeur|نبر|36.3312|8.8527
2354|kef|Sakiet Sidi Youssef|ساقية سيدي يوسف|36.2404|8.4649
2355|kef|Tajerouine|تاجروين|35.9717|8.5683
2356|kef|Kalaat Senan|قلعة سنان|35.7951|8.3527
2357|kef|Kalaat Khasba|القلعة الخصبة|35.7125|8.5637
2358|kef|Djérissa|الجريصة|35.8357|8.6665
2359|kef|El Ksour|القصور|35.7984|8.9389
2360|kef|Dahmani|الدهماني|35.9768|8.7934
2361|kef|Sers|السرس|36.0441|9.0535
2362|kef|Touiref|الطويرف|36.3393|8.6078
2451|siliana|Siliana Nord|سليانة الشمالية|36.0610|9.2285
2452|siliana|Siliana Sud|سليانة الجنوبية|35.9857|9.3777
2453|siliana|Bou Arada|بوعرادة|36.3577|9.6578
2454|siliana|Gaafour|قعفور|36.2415|9.3298
2455|siliana|El Krib|الكريب|36.3291|9.0562
2456|siliana|Sidi Bourouis|سيدي بورويس|36.1833|9.1347
2457|siliana|Makthar|مكثر|35.8642|9.1935
2458|siliana|Errouhia|الروحية|35.6995|9.1329
2459|siliana|Kesra|كسرى|35.7796|9.3864
2460|siliana|Bargou|برقو|36.0996|9.6111
2461|siliana|Aroussa|العروسة|36.3805|9.4458
3151|sousse|Sousse Medina|سوسة المدينة|35.8550|10.6125
3152|sousse|Sousse Erriadh|سوسة الرياض|35.8056|10.5953
3153|sousse|Sousse Jaouhara|سوسة جوهرة|35.8295|10.6096
3154|sousse|Sousse Sidi Abdelhamid|سوسة سيدي عبد الحميد|35.7869|10.6674
3155|sousse|Hammam Sousse|حمام سوسة|35.8521|10.5819
3156|sousse|Akouda|أكودة|35.9399|10.5321
3157|sousse|Kalaa Kebira|القلعة الكبرى|35.8696|10.3857
3158|sousse|Sidi Bou Ali|سيدي بو علي|35.9562|10.4404
3159|sousse|Hergla|هرقلة|36.0374|10.4559
3160|sousse|Enfidha|النفيضة|36.0992|10.3013
3161|sousse|Bouficha|بوفيشة|36.3000|10.4446
3162|sousse|Kondar|كندار|35.9342|10.2888
3163|sousse|Sidi El Heni|سيدي الهاني|35.7395|10.3001
3164|sousse|Msaken|مساكن|35.7127|10.5262
3165|sousse|Kalaa Sghira|القلعة الصغرى|35.8164|10.5429
3166|sousse|Zaouia Ksibet Thrayet|الزاوية قصيبة الثريات|35.7602|10.6423
3251|monastir|Monastir|المنستير|35.7566|10.8007
3252|monastir|El Ouerdanine|الوردانين|35.6922|10.6723
3253|monastir|Sahline|الساحلين|35.7311|10.7175
3254|monastir|Zeramdine|زرمدين|35.5417|10.5715
3255|monastir|Beni Hassen|بني حسان|35.5256|10.7668
3256|monastir|Jammel|جمّال|35.6192|10.7664
3257|monastir|Bembla|بنبلة|35.6852|10.7492
3258|monastir|Moknine|المكنين|35.5753|10.9001
3259|monastir|Bekalta|البقالطة|35.5873|10.9968
3260|monastir|Teboulba|طبلبة|35.6360|10.9573
3261|monastir|Ksar Hellal|قصر هلال|35.6474|10.8802
3262|monastir|Ksibet El Mediouni|قصيبة المديوني|35.6759|10.8286
3263|monastir|Sayada-Lamta-Bou Hjar|صيادة - لمطة - بوحجر|35.6705|10.8717
3351|mahdia|Mahdia|المهدية|35.5006|10.9829
3352|mahdia|Bou Merdès|بومرداس|35.4254|10.6815
3353|mahdia|Ouled Chamekh|أولاد الشامخ|35.4457|10.3004
3354|mahdia|Chorbane|شربان|35.1936|10.4491
3355|mahdia|Hebira|هبيرة|35.1862|10.2782
3356|mahdia|Essouassi|السواسي|35.3410|10.5495
3357|mahdia|El Jem|الجم|35.2896|10.6945
3358|mahdia|Chebba|الشابة|35.2368|11.0547
3359|mahdia|Melloulech|ملولش|35.1578|10.9932
3360|mahdia|Sidi Alouane|سيدي علوان|35.2138|10.8625
3361|mahdia|Ksour Essef|قصور الساف|35.4148|10.9955
3362|mahdia|Rejiche|رجيش|35.4619|11.0328
3363|mahdia|El Bradâa|البرادعة|35.3530|10.9928
3451|sfax|Sfax Ville|صفاقس المدينة|34.7554|10.7590
3452|sfax|Sfax Ouest|صفاقس الغربية|34.7369|10.7205
3453|sfax|Sakiet Ezzit|ساقية الزيت|34.8947|10.7369
3454|sfax|Sakiet Eddaier|ساقية الدائر|34.8404|10.8261
3455|sfax|Sfax Sud|صفاقس الجنوبية|34.8402|10.6554
3456|sfax|Thyna|طينة|34.6814|10.6813
3457|sfax|Agareb|عقارب|34.7591|10.4263
3458|sfax|Jebeniana|جبنيانة|35.0889|10.8734
3459|sfax|El Amra|العامرة|34.9512|10.8595
3460|sfax|El Hencha|الحنشة|35.1379|10.7141
3461|sfax|Menzel Chaker|منزل شاكر|34.9761|10.4904
3462|sfax|El Ghraiba|الغريبة|34.5073|10.1961
3463|sfax|Bir Ali Ben Khalifa|بئر علي بن خليفة|34.7183|10.0921
3464|sfax|Skhira|الصخيرة|34.3156|9.9690
3465|sfax|El Mahrès|المحرس|34.5813|10.4559
3466|sfax|Kerkennah|قرقنة|34.7474|11.2579
4151|kairouan|Kairouan Nord|القيروان الشمالية|35.7405|10.0570
4152|kairouan|Kairouan Sud|القيروان الجنوبية|35.6208|10.1984
4153|kairouan|Chebika|الشبيكة|35.5931|9.9093
4154|kairouan|Sbikha|السبيخة|35.9218|9.9466
4155|kairouan|El Ouslatia|الوسلاتية|35.8750|9.6190
4156|kairouan|Haffouz|حفوز|35.6471|9.7283
4157|kairouan|El Alâa|العلاء|35.6583|9.4743
4158|kairouan|Hajeb El Ayoun|حاجب العيون|35.3960|9.5958
4159|kairouan|Nasrallah|نصر الله|35.2561|9.8338
4160|kairouan|Echrarda|الشراردة|35.1414|10.0644
4161|kairouan|Bouhajla|بوحجلة|35.3710|10.0430
4162|kairouan|Aïn Djeloula|عين جلولة|35.8009|9.7766
4163|kairouan|Menzel Mehiri|منزل المهيري|35.4363|9.8311
4251|kasserine|Kasserine Nord|القصرين الشمالية|35.1955|8.8002
4252|kasserine|Kasserine Sud|القصرين الجنوبية|35.0983|8.7295
4253|kasserine|Ezzouhour|الزهور|35.1591|8.8318
4254|kasserine|Hassi Ferid|حاسي الفريد|34.9292|8.8899
4255|kasserine|Sbeitla|سبيطلة|35.3298|9.0158
4256|kasserine|Sbiba|سبيبة|35.4757|9.1916
4257|kasserine|Djedeliane|جدليان|35.6684|8.8971
4258|kasserine|El Ayoun|العيون|35.5035|8.8995
4259|kasserine|Thala|تالة|35.5522|8.6698
4260|kasserine|Hidra|حيدرة|35.5647|8.4627
4261|kasserine|Foussana|فوسانة|35.3204|8.6336
4262|kasserine|Feriana|فريانة|35.0024|8.4499
4263|kasserine|Majel Bel Abbès|ماجل بالعباس|34.7471|8.5580
4351|sidi_bouzid|Sidi Bouzid Ouest|سيدي بوزيد الغربية|35.0610|9.3851
4352|sidi_bouzid|Sidi Bouzid Est|سيدي بوزيد الشرقية|35.0756|9.6048
4353|sidi_bouzid|Jelma|جلمة|35.3757|9.3517
4354|sidi_bouzid|Cebalet Ouled Asker|سبالة أولاد عسكر|35.1770|9.3114
4355|sidi_bouzid|Bir El Hafey|بئر الحفي|34.9524|9.2749
4356|sidi_bouzid|Sidi Ali Ben Aoûn|سيدي علي بن عون|34.7992|9.1209
4357|sidi_bouzid|Menzel Bouzaïane|منزل بوزيان|34.6472|9.3868
4358|sidi_bouzid|Meknassy|المكناسي|34.6081|9.6088
4359|sidi_bouzid|Souk Jedid|سوق الجديد|34.8422|9.5500
4360|sidi_bouzid|Mezzouna|المزونة|34.4796|9.7853
4361|sidi_bouzid|Regueb|الرقاب|34.8264|9.8127
4362|sidi_bouzid|Ouled Haffouz|أولاد حفوز|35.0977|9.8350
4363|sidi_bouzid|Essaida|السعيدة|34.9780|9.9491
4364|sidi_bouzid|El Hichria|الهيشرية|34.8889|9.4197
5151|gabes|Gabès Ville|قابس المدينة|33.8891|10.0998
5152|gabes|Gabès Ouest|قابس الغربية|33.8751|9.9655
5153|gabes|Gabès Sud|قابس الجنوبية|33.7868|10.0267
5154|gabes|Ghanouch|غنوش|33.9399|10.0541
5155|gabes|El Metouia|المطوية|34.0785|9.9813
5156|gabes|Menzel El Habib|منزل الحبيب|34.1285|9.7681
5157|gabes|El Hamma|الحامة|33.7825|9.8313
5158|gabes|Matmata|مطماطة|33.4104|9.7927
5159|gabes|Nouvelle Matmata|مطماطة الجديدة|33.6071|10.0650
5160|gabes|Mareth|مارث|33.6251|10.2719
5161|gabes|Dkhilet Toujane|دخيلة توجان|33.4556|10.1394
5162|gabes|Oudhref|وذرف|34.1539|9.9669
5163|gabes|Habib Thameur Bouatouch|الحبيب ثامر بوعطوش|33.9201|9.4710
5251|medenine|Medenine Nord|مدنين الشمالية|33.3976|10.3383
5252|medenine|Medenine Sud|مدنين االجنوبية|33.3496|10.6300
5253|medenine|Beni Khedech|بني خداش|33.2097|10.1222
5254|medenine|Ben Gardane|بنقردان|33.0012|11.2911
5255|medenine|Zarzis|جرجيس|33.4282|10.9664
5256|medenine|Djerba Houmet Souk|جربة حومة السوق|33.8588|10.8207
5257|medenine|Djerba Midoun|جربة ميدون|33.7637|10.9297
5258|medenine|Djerba Ajim|جربة أجيم|33.7764|10.7948
5259|medenine|Sidi Makhlouf|سيدي مخلوف|33.5171|10.4742
5351|tataouine|Tataouine Nord|تطاوين الشمالية|32.6374|10.6465
5352|tataouine|Tataouine Sud|تطاوين الجنوبية|32.7900|10.1686
5353|tataouine|Smâr|الصمار|33.0245|10.9119
5354|tataouine|Bir Lahmar|بئر الأحمر|33.1525|10.4588
5355|tataouine|Ghomrassen|غمراسن|33.0458|10.2528
5356|tataouine|Dhehiba|الذهيبة|31.8691|10.4278
5357|tataouine|Remada|رمادة|32.1830|9.6385
5358|tataouine|Beni Mehira|بني مهيرة|32.7655|10.9841
6151|gafsa|Gafsa Nord|قفصة الشمالية|34.5443|8.8377
6152|gafsa|Sidi Aïch|سيدي عيش|34.6954|8.8552
6153|gafsa|El Ksar|القصر|34.4395|8.9447
6154|gafsa|Gafsa Sud|قفصة الجنوبية|34.4015|8.6351
6155|gafsa|Oum El Araies|أم العرائس|34.5328|8.3463
6156|gafsa|Redeyef|الرديف|34.3356|8.1356
6157|gafsa|Metlaoui|المتلوي|34.2511|8.3574
6158|gafsa|Mdhila|المضيلة|34.2234|8.6973
6159|gafsa|El Guetar|القطار|34.2616|8.9995
6160|gafsa|Belkhir|بلخير|34.3182|9.4211
6161|gafsa|Sened|السند|34.6320|9.1982
6162|gafsa|Sidi Boubaker|سيدي بوبكر|34.6905|8.3209
6163|gafsa|Zannouch|زانوش|34.4908|9.0556
6251|tozeur|Tozeur|توزر|33.7924|8.1725
6252|tozeur|Degache|دقاش|33.9360|8.3484
6253|tozeur|Tameghza|تمغزة|34.2085|7.8997
6254|tozeur|Nefta|نفطة|33.7645|7.8884
6255|tozeur|Hazoua|حزوة|33.8991|7.6380
6256|tozeur|El Hamma du Jérid|حامة الجريد|34.1123|8.1725
6351|kebili|Kébili Sud|قبلي الجنوبية|33.6203|9.0718
6352|kebili|Kébili Nord|قبلي الشمالية|33.8125|9.1687
6353|kebili|Souk El Ahad|سوق الأحد|33.9128|8.8069
6354|kebili|Douz Nord|دوز الشمالية|33.2991|9.4535
6355|kebili|Douz Sud|دوز الجنوبية|32.8884|9.2532
6356|kebili|El Faouar|الفوار|33.1063|8.5354
6357|kebili|Rjim Maatoug|رجيم معتوق|33.3368|7.9943
"""
}
