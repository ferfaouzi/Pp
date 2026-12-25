#!/usr/bin/env python3
"""Génère assets/demo/listings.json et external_prices.csv. Données d'exemple : marques fictives, aucun numéro, aucun prix réel."""
import json, pathlib
def T(s):
    f, a, e = [x.strip() for x in s.split("|")]; return dict(fr=f, ar=a, en=e)
def im(n, k=3): return [f"{n}_{i+1}" for i in range(k)]
D = []
def add(id, cat, sub, title, desc, gov, seller, age, **k): D.append(dict(id=id, category=cat, sub=sub, title=T(title), description=T(desc), governorate=gov, seller=seller, ageHours=age, **k))
A, B, C = "Boutique DEMO Jasmin", "Comptoir DEMO Olivier", "Atelier DEMO Médina"
FIX = "Annonce d'exemple pour découvrir TUNISOUM."
# Valeurs courtes écrites en français dans les annonces ; les unités (Go, V, kW) restent identiques.
WORDS = {k.strip(): dict(ar=a.strip(), en=e.strip()) for k, a, e in (l.split("|") for l in """
Petite rayure sur le capot|خدش صغير على الغطاء|Small scratch on the lid
Peinture écaillée sur le capot|طلاء مقشر على الغطاء|Chipped paint on the cover
Siège à refaire, légère fuite au vérin gauche|المقعد يحتاج إلى إصلاح، تسرب خفيف في الرافعة اليسرى|Seat needs work, slight leak on the left ram
Traces d'usage sur le plateau|آثار استعمال على السطح|Signs of use on the top
1 mois|شهر واحد|1 month
3 mois|3 أشهر|3 months
6 mois|6 أشهر|6 months
1 an|سنة واحدة|1 year
2 ans|سنتان|2 years
3 ans|3 سنوات|3 years
10 ans|10 سنوات|10 years
6,5 pouces|6.5 بوصة|6.5 inches
14 pouces|14 بوصة|14 inches
55 pouces|55 بوصة|55 inches
Bleu|أزرق|Blue
Blanc|أبيض|White
Noir et bleu|أسود وأزرق|Black and blue
1500 tr/min|1500 دورة/دقيقة|1500 rpm
75 ch|75 حصان|75 hp
Cuivre|نحاس|Copper
Carton de 48|كرتونة 48|Case of 48
Carton de 200|كرتونة 200|Box of 200
Tunisie|تونس|Tunisia
Sfax|صفاقس|Sfax
Tunis|تونس|Tunis
Verre|زجاج|Glass
Acier zingué|فولاذ مغلفن|Zinc-plated steel
Bois massif|خشب صلب|Solid wood
Windows, réseau, sauvegarde|Windows، الشبكات، النسخ الاحتياطي|Windows, networking, backup
Kotlin, Compose, publication|Kotlin، Compose، النشر|Kotlin, Compose, publishing
Automatisme, câblage|الأتمتة والأسلاك|Automation, wiring
CMS, soudure, test|CMS، لحام، اختبار|SMT, soldering, testing
Lun–Ven 9h–17h|الاثنين–الجمعة 9:00–17:00|Mon–Fri 9:00–17:00
Sam 10h–13h|السبت 10:00–13:00|Sat 10:00–13:00
Sur rendez-vous|بموعد|By appointment
Lun–Sam|الاثنين–السبت|Mon–Sat
Tous les jours|كل يوم|Every day
Camionnette fermée|شاحنة خفيفة مغلقة|Closed van
Tunis, Sousse, Sfax|تونس، سوسة، صفاقس|Tunis, Sousse, Sfax
Moteur électrique|محرك كهربائي|Electric motor
""".strip().splitlines())}
add("phone", "phones", "smartphones", "Smartphone Nova X5 — 256 Go — 8 Go RAM — Neuf|هاتف ذكي Nova X5 — 256 Go — 8 Go RAM — جديد|Nova X5 smartphone — 256 GB — 8 GB RAM — New",
 "Téléphone neuf sous emballage. Écran 6,5 pouces, double SIM, chargeur fourni. Retrait en boutique ou livraison.|هاتف جديد في علبته. شاشة 6.5 بوصة، شريحتان، مع الشاحن. الاستلام من المحل أو التوصيل.|New, sealed phone. 6.5-inch screen, dual SIM, charger included. Pick-up or delivery.",
 "tunis", A, 3, brand="Nova", model="X5", reference="NV-X5-256", condition="NEW", priceMode="NEGOTIABLE", price=1150000, oldPrice=1290000, quantity=6, delivery=True, warranty="1 an", attributes=dict(storage="256 Go", ram="8 Go", screen="6,5 pouces", battery="5000 mAh", color="Bleu"), images=im("smartphone"))
add("laptop", "computing", "laptops", "PC portable NovaBook 14 — Core i5 — 16 Go RAM — SSD 512 Go — Très bon état|حاسوب محمول NovaBook 14 — Core i5 — 16 Go RAM — SSD 512 Go — حالة جيدة جدا|NovaBook 14 laptop — Core i5 — 16 GB RAM — 512 GB SSD — Very good condition",
 "Utilisé un an au bureau. Batterie 6 heures, clavier AZERTY rétroéclairé. Livré avec chargeur et housse.|استُعمل سنة في المكتب. البطارية تدوم 6 ساعات ولوحة مفاتيح مضيئة. مع الشاحن والحقيبة.|Used for one year in an office. Battery lasts 6 hours, backlit keyboard. Comes with charger and sleeve.",
 "sousse", B, 9, brand="Nova", model="NovaBook 14", reference="NB14-16", condition="VERY_GOOD", priceMode="NEGOTIABLE", price=1480000, delivery=True, warranty="3 mois", defects="Petite rayure sur le capot", attributes=dict(cpu="Core i5", ram="16 Go", storage="512 Go", screen="14 pouces"), images=im("laptop", 4))
add("laptop8", "computing", "laptops", "PC portable NovaBook 14 — Core i5 — 8 Go RAM — SSD 512 Go — Très bon état|حاسوب محمول NovaBook 14 — Core i5 — 8 Go RAM — SSD 512 Go — حالة جيدة جدا|NovaBook 14 laptop — Core i5 — 8 GB RAM — 512 GB SSD — Very good condition",
 "Même modèle avec 8 Go de mémoire, extensible. Batterie remplacée récemment, chargeur fourni.|نفس الطراز بذاكرة 8 Go قابلة للزيادة. البطارية جديدة والشاحن موجود.|Same model with 8 GB of memory, expandable. Battery replaced recently, charger included.",
 "ariana", A, 50, brand="Nova", model="NovaBook 14", reference="NB14-8", condition="VERY_GOOD", price=1190000, warranty="3 mois", attributes=dict(cpu="Core i5", ram="8 Go", storage="512 Go", screen="14 pouces"), images=["laptop_2", "laptop_1", "laptop_3"])
for i, (s, g, p, h, old) in enumerate(((A, "tunis", 210000, 5, 245000), (B, "monastir", 225000, 30, None))):
    add(f"ssd{i+1}", "computing", "storage", "Disque SSD Nova S1 — 1 To — Neuf|قرص SSD Nova S1 — 1 To — جديد|Nova S1 SSD — 1 TB — New",
     "SSD 2,5 pouces SATA pour PC et portable. Emballage d'origine, facture disponible.|قرص SSD مقاس 2.5 بوصة SATA للحاسوب المكتبي والمحمول. في علبته مع فاتورة.|2.5-inch SATA SSD for desktops and laptops. Original packaging, invoice available.",
     g, s, h, brand="Nova", model="S1", reference="NV-S1-1T", condition="NEW", price=p, **({"oldPrice": old} if old else {}), saleMode="BOTH", tiers=[dict(minQty=5, unitMillimes=p-10000), dict(minQty=20, unitMillimes=p-20000)], quantity=40, delivery=True, warranty="2 ans", attributes=dict(storage="1 To"), images=im("ssd"))
add("motor", "electricity", "motors", "Moteur électrique triphasé 2,2 kW — 400 V — 50 Hz — Occasion|محرك كهربائي ثلاثي الطور 2.2 kW — 400 V — 50 Hz — مستعمل|Three-phase electric motor 2.2 kW — 400 V — 50 Hz — Used",
 "Moteur démonté d'une ligne arrêtée, testé sous tension. Roulements changés. Fixation à pattes.|محرك من خط إنتاج متوقف، تمت تجربته تحت الجهد. الرولمان جديد. تثبيت بالأرجل.|Removed from a stopped production line, tested under power. New bearings. Foot mounted.",
 "sfax", C, 14, brand="Novamot", model="M100L", reference="NM-100L-4", condition="GOOD", priceMode="NEGOTIABLE", saleMode="BOTH", price=500000, tiers=[dict(minQty=5, unitMillimes=470000), dict(minQty=10, unitMillimes=450000)], quantity=12, warranty="1 mois", defects="Peinture écaillée sur le capot", attributes=dict(power="2,2 kW", voltage="400 V", frequency="50 Hz", speed="1500 tr/min", current="4,9 A"), images=im("motor"))
add("tractor", "agriculture", "tractors", "Tracteur Agrinova T75 — 75 ch — 2014 — 4 200 heures|جرار Agrinova T75 — 75 حصان — 2014 — 4200 ساعة|Agrinova T75 tractor — 75 hp — 2014 — 4,200 hours",
 "Tracteur entretenu, quatre roues motrices, cabine fermée. Pneus arrière à 60 %. Visible sur rendez-vous.|جرار معتنى به، دفع رباعي، مقصورة مغلقة. العجلات الخلفية 60%. المعاينة بموعد.|Well-maintained four-wheel-drive tractor with closed cab. Rear tyres at 60%. Viewing by appointment.",
 "beja", "Ferme DEMO Béja", 26, brand="Agrinova", model="T75", condition="GOOD", priceMode="NEGOTIABLE", price=46500000, defects="Siège à refaire, légère fuite au vérin gauche", attributes=dict(year="2014", power="75 ch", hours="4200"), images=im("tractor", 4))
add("breaker", "electricity", "breakers", "Disjoncteur Novelec C16 — 230/400 V — Neuf|قاطع كهربائي Novelec C16 — 230/400 V — جديد|Novelec C16 circuit breaker — 230/400 V — New",
 "Disjoncteur modulaire courbe C, montage rail DIN. Tarif dégressif pour électriciens et tableautiers.|قاطع منحنى C للتركيب على سكة DIN. سعر تنازلي للكهربائيين.|C-curve modular breaker, DIN rail mount. Volume pricing for electricians.",
 "ben_arous", C, 40, brand="Novelec", model="C16", reference="NE-C16", condition="NEW", saleMode="BOTH", price=25000, tiers=[dict(minQty=10, unitMillimes=22000), dict(minQty=50, unitMillimes=19000), dict(minQty=100, unitMillimes=17000)], quantity=800, delivery=True, warranty="1 an", attributes=dict(current="16 A", voltage="400 V"), images=im("breakers"))
add("cable", "electricity", "cables", "Câble souple 2,5 mm² — couronne 100 m — Cuivre|كابل مرن 2.5 مم² — لفة 100 م — نحاس|Flexible cable 2.5 mm² — 100 m coil — Copper",
 "Couronnes rouges, bleues et jaunes. Conducteur cuivre. Prix par couronne, remise dès 10 couronnes.|لفات حمراء وزرقاء وصفراء. ناقل نحاس. السعر للّفة مع تخفيض من 10 لفات.|Red, blue and yellow coils. Copper conductor. Price per coil, discount from 10 coils.",
 "sfax", C, 60, brand="Novelec", condition="NEW", saleMode="WHOLESALE", price=145000, tiers=[dict(minQty=10, unitMillimes=132000), dict(minQty=50, unitMillimes=121000)], quantity=300, delivery=True, attributes=dict(section="2,5 mm²", length="100 m", material="Cuivre"), images=im("cable"))
add("washer", "appliances", "washers", "Machine à laver NovaWash 8 kg — Neuve|آلة غسيل NovaWash 8 كغ — جديدة|NovaWash 8 kg washing machine — New",
 "Chargement frontal, 15 programmes, départ différé. Livraison et mise en service possibles.|تعبئة أمامية، 15 برنامجا، تشغيل مؤجل. التوصيل والتركيب ممكنان.|Front loading, 15 programmes, delayed start. Delivery and installation available.",
 "nabeul", A, 20, brand="Nova", model="Wash 8", reference="NW-8", condition="NEW", price=1390000, oldPrice=1550000, quantity=4, delivery=True, warranty="2 ans", attributes=dict(capacity="8 kg", power="2000 W", color="Blanc"), images=im("washer"))
add("ac", "appliances", "aircon", "Climatiseur NovaAir 12000 BTU — chaud et froid|مكيف NovaAir 12000 BTU — ساخن وبارد|NovaAir 12,000 BTU air conditioner — hot and cold",
 "Unité intérieure et extérieure, télécommande et kit de pose. Installation sur devis.|وحدة داخلية وخارجية مع جهاز التحكم وطقم التركيب. التركيب حسب الطلب.|Indoor and outdoor units, remote control and fitting kit. Installation on quotation.",
 "gabes", B, 75, brand="Nova", model="Air 12", condition="NEW", priceMode="NEGOTIABLE", price=1690000, quantity=8, delivery=True, warranty="3 ans", attributes=dict(capacity="12000 BTU", color="Blanc"), images=im("aircon"))
add("tv", "audiovisual", "tv", "Téléviseur Nova 55 pouces 4K — Reconditionné|تلفاز Nova مقاس 55 بوصة 4K — مجدد|Nova 55-inch 4K TV — Refurbished",
 "Dalle vérifiée, sans pixel mort. Pieds et télécommande fournis.|الشاشة مفحوصة دون نقاط ميتة. مع القاعدة وجهاز التحكم.|Panel checked, no dead pixels. Stand and remote control included.",
 "sousse", B, 33, brand="Nova", model="V55", condition="REFURBISHED", price=1250000, delivery=True, warranty="6 mois", attributes=dict(screen="55 pouces"), images=im("tv"))
add("sardines", "food", "sardines", "Sardines à l'huile d'olive — carton de 48 × 125 g|سردين بزيت الزيتون — كرتونة 48 × 125 غ|Sardines in olive oil — case of 48 × 125 g",
 "Vente au carton pour épiceries, restaurants et hôtels. Date limite supérieure à deux ans.|بيع بالكرتونة للعطارة والمطاعم والنزل. الصلاحية أكثر من سنتين.|Sold by the case to grocers, restaurants and hotels. Best before in more than two years.",
 "mahdia", "Grossiste DEMO Mahdia", 7, condition="NEW", saleMode="WHOLESALE", price=134400, unit="CARTON", tiers=[dict(minQty=10, unitMillimes=127000), dict(minQty=50, unitMillimes=119000)], quantity=400, delivery=True, attributes=dict(packaging="Carton de 48", weight="125 g", origin="Tunisie"), images=im("sardines"))
add("oil", "food", "oil", "Huile d'olive extra vierge — bouteille 1 L|زيت زيتون بكر ممتاز — قارورة 1 ل|Extra virgin olive oil — 1 L bottle",
 "Récolte de l'année, première pression à froid. Au détail ou par carton de 12.|محصول السنة، عصرة أولى على البارد. بالتفصيل أو بكرتونة 12.|This year's harvest, first cold pressing. Single bottles or cases of 12.",
 "sfax", "Moulin DEMO Sfax", 11, condition="NEW", saleMode="BOTH", price=24000, unit="LITRE", tiers=[dict(minQty=12, unitMillimes=22000), dict(minQty=120, unitMillimes=20500)], quantity=2000, delivery=True, attributes=dict(capacity="1 L", origin="Sfax", packaging="Verre"), images=im("oil"))
add("boards", "wood", "panels", "Panneaux MDF et plaqués — 260 × 150 cm|ألواح MDF وخشب — 260 × 150 صم|MDF and veneered panels — 260 × 150 cm",
 "Plusieurs épaisseurs en stock. Découpe à la demande.|عدة سماكات متوفرة. القص حسب الطلب.|Several thicknesses in stock. Cutting on request.",
 "ben_arous", C, 90, condition="NEW", priceMode="QUOTE", saleMode="BOTH", quantity=500, delivery=True, attributes=dict(material="MDF", dimensions="260 × 150 cm"), images=im("boards"))
add("bolts", "hardware", "screws", "Boulons M12 classe 8.8 — carton de 200|براغي M12 درجة 8.8 — كرتونة 200|M12 bolts class 8.8 — box of 200",
 "Vis, écrous et rondelles zingués. Vente en gros aux ateliers et entreprises.|براغي وصواميل وحلقات مغلفنة. بيع بالجملة للورشات والمؤسسات.|Zinc-plated bolts, nuts and washers. Wholesale to workshops and companies.",
 "manouba", C, 110, condition="NEW", saleMode="WHOLESALE", price=96000, unit="CARTON", tiers=[dict(minQty=5, unitMillimes=89000)], quantity=60, attributes=dict(material="Acier zingué", dimensions="M12 × 60", packaging="Carton de 200"), images=im("bolts"))
add("solar", "energy", "solar", "Panneau solaire Novasol 450 W — Neuf|لوح شمسي Novasol 450 W — جديد|Novasol 450 W solar panel — New",
 "Panneau monocristallin avec cadre aluminium. Remise dès 10 panneaux.|لوح أحادي البلورة بإطار ألومنيوم. تخفيض من 10 ألواح.|Monocrystalline panel with aluminium frame. Discount from 10 panels.",
 "kairouan", B, 48, brand="Novasol", model="450M", condition="NEW", saleMode="BOTH", price=420000, tiers=[dict(minQty=10, unitMillimes=395000)], quantity=120, delivery=True, warranty="10 ans", attributes=dict(power="450 W", voltage="41 V"), images=im("solar"))
add("table", "wood", "furniture", "Table en bois massif avec deux chaises — Bon état|طاولة خشب مع كرسيين — حالة جيدة|Solid wood table with two chairs — Good condition",
 "Table de 140 cm avec deux chaises assorties. À retirer sur place.|طاولة 140 صم مع كرسيين. الاستلام على عين المكان.|140 cm table with two matching chairs. Pick-up only.",
 "bizerte", "Particulier DEMO", 18, condition="GOOD", priceMode="NEGOTIABLE", price=380000, defects="Traces d'usage sur le plateau", attributes=dict(material="Bois massif", dimensions="140 × 70 × 75 cm"), images=im("table"))
add("headset", "audiovisual", "audio", "Casque sans fil Nova H2 — Neuf|سماعة لاسلكية Nova H2 — جديدة|Nova H2 wireless headset — New",
 "Autonomie 30 heures annoncée par la boutique, micro intégré, câble USB-C.|تدوم 30 ساعة حسب المحل، ميكروفون مدمج وكابل USB-C.|30-hour battery life according to the shop, built-in microphone, USB-C cable.",
 "tunis", A, 28, brand="Nova", model="H2", condition="NEW", price=165000, oldPrice=199000, quantity=25, delivery=True, warranty="1 an", attributes=dict(color="Noir et bleu"), images=im("headset"))
add("board", "electronics", "arduino", "Carte Nova Board compatible Arduino — Neuve|بطاقة Nova Board متوافقة مع أردوينو — جديدة|Nova Board, Arduino compatible — New",
 "Pour étudiants et projets : câble USB et exemples fournis. Prix réduit pour les écoles.|للطلبة والمشاريع مع كابل USB وأمثلة. سعر خاص للمدارس.|For students and projects: USB cable and examples included. Lower price for schools.",
 "monastir", "Électronique DEMO Monastir", 16, brand="Nova", model="Board 328", condition="NEW", saleMode="BOTH", price=38000, tiers=[dict(minQty=10, unitMillimes=34000), dict(minQty=30, unitMillimes=31000)], quantity=150, delivery=True, attributes=dict(voltage="5 V"), images=im("board"))
add("wanted", "electricity", "cables", "نلوج على 100 كوس بطارية بالجملة|نلوج على 100 كوس بطارية بالجملة|Looking for 100 battery terminals, wholesale",
 "Je cherche 100 cosses de batterie en gros, à Tunis. Prix selon votre offre.|نلوج على 100 كوس بطارية بالجملة في تونس. السعر على حسب العرض.|Looking for 100 battery terminals wholesale in Tunis. Price according to your offer.",
 "tunis", "Acheteur DEMO", 4, kind="WANTED", priceMode="QUOTE", saleMode="WHOLESALE", quantity=100)
add("wanted2", "food", "horeca", "Recherche fournisseur de légumes pour restaurant|مطعم يبحث عن مزود خضر|Restaurant looking for a vegetable supplier",
 "Livraison trois fois par semaine, environ 80 kg par livraison. Budget par kilogramme.|توصيل ثلاث مرات في الأسبوع، حوالي 80 كغ كل مرة. الميزانية بالكيلوغرام.|Delivery three times a week, around 80 kg each time. Budget per kilogram.",
 "sousse", "Restaurant DEMO", 22, kind="WANTED", price=2200, unit="KG", saleMode="WHOLESALE", quantity=80, delivery=True)
add("consult1", "computing", "maintenance", "Consultation informatique — 15 minutes gratuites|استشارة إعلامية — 15 دقيقة مجانية|IT consultation — 15 minutes free",
 "PC lent, réseau, sauvegardes : premier échange gratuit de 15 minutes. Intervention ensuite sur devis.|حاسوب بطيء، شبكة، نسخ احتياطي: أول 15 دقيقة مجانية. التدخل بعد ذلك حسب عرض سعر.|Slow PC, network, backups: first 15-minute talk is free. Work afterwards on quotation.",
 "tunis", "Consultant DEMO Informatique", 6, kind="CONSULTATION", priceMode="FREE", quantity=None, attributes=dict(duration="15 min", skills="Windows, réseau, sauvegarde", languages="العربية, Français", availability="Lun–Ven 9h–17h"))
add("consult2", "software", "android", "Conseil pour votre application Android — 20 minutes gratuites|نصائح لتطبيقك أندرويد — 20 دقيقة مجانية|Advice for your Android app — 20 minutes free",
 "Clarifier le besoin et les étapes. Le développement est chiffré séparément, sur devis.|توضيح الحاجة والمراحل. التطوير يُحسب على حدة حسب عرض سعر.|Clarify the need and the steps. Development is priced separately on quotation.",
 "sfax", "Consultant DEMO Android", 31, kind="CONSULTATION", priceMode="FREE", quantity=None, attributes=dict(duration="20 min", skills="Kotlin, Compose, publication", languages="Français, English", availability="Sam 10h–13h"))
add("consult3", "electricity", "maintenance", "Diagnostic d'armoire électrique industrielle|تشخيص خزانة كهربائية صناعية|Industrial electrical cabinet diagnosis",
 "Visite et rapport écrit. Consultation payante, déplacement inclus dans le Grand Tunis.|زيارة وتقرير مكتوب. استشارة بمقابل، التنقل مشمول في تونس الكبرى.|Visit and written report. Paid consultation, travel included in Greater Tunis.",
 "ben_arous", C, 70, kind="CONSULTATION", price=90000, unit="JOB", quantity=None, attributes=dict(duration="2 h", skills="Automatisme, câblage", availability="Sur rendez-vous"))
add("service", "electronics", "repair", "Réparation de cartes électroniques industrielles|تصليح بطاقات إلكترونية صناعية|Industrial circuit board repair",
 "Diagnostic puis devis avant toute réparation. Alimentations, variateurs, automates.|تشخيص ثم عرض سعر قبل أي تصليح. مزودات طاقة، مغيرات سرعة، أوتومات.|Diagnosis then quotation before any repair. Power supplies, drives, controllers.",
 "sfax", C, 44, kind="SERVICE", priceMode="QUOTE", quantity=None, attributes=dict(skills="CMS, soudure, test", availability="Lun–Sam"), images=["board_3", "board_1"])
add("van", "transport", "intercity", "Camionnette fermée 1,5 t — Tunis, Sousse, Sfax|شاحنة خفيفة مغلقة 1.5 ط — تونس، سوسة، صفاقس|1.5 t closed van — Tunis, Sousse, Sfax",
 "Transport de cartons, palettes et petits meubles entre gouvernorats. Prix selon trajet et poids.|نقل الكراتين والباليت والأثاث الخفيف بين الولايات. السعر حسب المسافة والوزن.|Boxes, pallets and small furniture between governorates. Price depends on route and weight.",
 "sousse", "Transporteur DEMO Sahel", 12, kind="TRANSPORT_OFFER", priceMode="QUOTE", quantity=None, attributes=dict(vehicle="Camionnette fermée", payload="1,5 t", zones="Tunis, Sousse, Sfax", availability="Tous les jours"), images=im("van"))
add("needvan", "transport", "machines", "À transporter : moteur de 60 kg, Sfax → Tunis|للنقل: محرك 60 كغ من صفاقس إلى تونس|To transport: 60 kg motor, Sfax → Tunis",
 "Un moteur électrique sur palette. Chargement au chariot possible au départ.|محرك كهربائي على باليت. الشحن بالرافعة ممكن في الانطلاق.|One electric motor on a pallet. Forklift loading available at departure.",
 "sfax", C, 15, kind="TRANSPORT_REQUEST", priceMode="QUOTE", quantity=1, attributes={"from": "Sfax", "to": "Tunis", "goods": "Moteur électrique", "weight": "60 kg", "dimensions": "60 × 40 × 45 cm"}, images=["motor_1"])
for d in D:
    d["words"] = {v: WORDS[v] for v in [d.get("defects"), d.get("warranty"), *d.get("attributes", {}).values()] if v in WORDS}
root = pathlib.Path(__file__).resolve().parent.parent / "android/app/src/main/assets/demo"; root.mkdir(parents=True, exist_ok=True)
(root/"listings.json").write_text(json.dumps(D, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
rows = ["source,title,brand,model,reference,condition,price,currency,delivery_fee,warranty,url,collected_at,attributes",
 "Site DEMO 1,SSD Nova S1 1 To,Nova,S1,NV-S1-1T,NEW,239,TND,7,2 ans,,2026-12-20,storage=1 To",
 "Site DEMO 2 (Europe),SSD Nova S1 1 To,Nova,S1,NV-S1-1T,NEW,64.90,EUR,12,2 ans,,2026-12-19,storage=1 To",
 "Site DEMO 1,SSD Nova S1 2 To,Nova,S1,NV-S1-2T,NEW,395,TND,7,2 ans,,2026-12-20,storage=2 To",
 "Site DEMO 1,Smartphone Nova X5 256 Go,Nova,X5,NV-X5-256,NEW,1199,TND,0,1 an,,2026-12-20,storage=256 Go;ram=8 Go",
 "Site DEMO 3,Smartphone Nova X5 128 Go,Nova,X5,NV-X5-128,NEW,999,TND,8,1 an,,2026-12-18,storage=128 Go;ram=8 Go",
 "Site DEMO 1,NovaBook 14 Core i5 16 Go,Nova,NovaBook 14,NB14-16,NEW,1990,TND,0,1 an,,2026-12-20,cpu=Core i5;ram=16 Go;storage=512 Go",
 "Site DEMO 3,Machine à laver NovaWash 8 kg,Nova,Wash 8,NW-8,NEW,1449,TND,35,2 ans,,2026-12-18,capacity=8 kg"]
(root/"external_prices.csv").write_text("\n".join(rows)+"\n", encoding="utf-8")
print(len(D), "annonces DEMO")
