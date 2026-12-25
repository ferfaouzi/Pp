package tn.tunisoum.domain

/** Mots de tous les jours en Tunisie et leurs équivalents. Une recherche « كرهبة » trouve aussi « voiture » et « سيارة ». */
object Synonyms {
    private val groups: List<Set<String>> = """
        كرهبة سيارة karhba voiture car auto
        تلفون هاتف بورطابل telifoun telephone smartphone gsm phone
        ثلاجة فريجيدار frigidaire frigo refrigerateur fridge
        تلفزة تلفاز تلفزيون televiseur television tv
        حاسوب كمبيوتر ordinateur pc computer laptop
        مكيف كليماتيزور climatiseur clim climatisation
        فرن كوشة four oven
        بوطاقاز طباخ gaziniere cuisiniere cooker
        كميون شاحنة camion truck
        تراكتور جرار tracteur traktour tractor
        موتور محرك moteur motor engine
        باتري بطارية batterie battery
        دار منزل حوش maison house
        برطمان شقة appartement apartment
        صباط حذاء احذية chaussure chaussures sabbat shoes
        دبش ملابس حوايج vetement vetements habillement clothes
        بسكلات دراجة bicyclette velo bike
        زربية سجاد كليم tapis carpet
        خيط سلك كابل cable fil wire
        ضو انارة لامبة lampe ampoule eclairage lumiere
        بياسة قطعة piece pieces
        رولمان roulement roulements bearing
        بومبة مضخة pompe pump
        كومبريسور ضاغط compresseur compressor
        كرطونة كرتونة carton box
        باليت palette pallet
        بقرة بقر vache vaches bovin
        علوش خروف agneau mouton brebis
        زيتون olive olives
        دقلة تمر تمور dattes datte deglet
        حوت سمك poisson fish
        سميد semoule semolina
        فرينة دقيق farine flour
        طاولة table
        كرسي chaise chair
        فرش سرير lit bed
        خزانة بلاكار placard armoire
        برويطة brouette
        ميكانيسيان mecanicien mechanic
        بلومبي سباك plombier plumber
        تريسيان كهربائي electricien electrician
        نجار menuisier carpenter
        كراء ايجار location rent
        نقل ترانسبور transport livraison توصيل
        كاميرا camera
        شاشة ecran screen moniteur
        شارجور شاحن chargeur charger
        كيت سماعات ecouteurs casque earphones
        جديد neuf new
        مستعمل قديم occasion used
        صولد تخفيض promo promotion solde
    """.trimIndent().lines().map { l -> TextNormalizer.tokens(l).toSet() }
    private val index: Map<String, Set<String>> = buildMap<String, MutableSet<String>> { groups.forEach { g -> g.forEach { w -> getOrPut(w) { mutableSetOf() } += g } } }

    /** Le mot lui-même n'est pas dans la réponse. [word] doit déjà être normalisé. */
    fun of(word: String): Set<String> { val bare = bare(word); return (index[bare] ?: index[word]).orEmpty() - word - bare }
    fun bare(w: String) = if (w.startsWith("ال") && w.length > 4) w.drop(2) else w
}
