#!/usr/bin/env python3
"""Génère android/app/src/main/assets/catalog.json. Modifier les tables ci-dessous puis relancer : aucun code Android à changer."""
import json, pathlib

def T(s):
    fr, ar, en = [x.strip() for x in s.split("|")]
    return {"fr": fr, "ar": ar, "en": en}

# id: (nom, exemple, numérique, dans le titre)
ATTR = {
 "cpu": ("Processeur|المعالج|Processor", "Core i5", 0, 1), "ram": ("Mémoire RAM|الذاكرة RAM|RAM", "16 Go", 0, 1),
 "storage": ("Stockage|التخزين|Storage", "512 Go", 0, 1), "gpu": ("Carte graphique|بطاقة الرسومات|Graphics card", "", 0, 0),
 "screen": ("Écran|الشاشة|Screen", "15,6 pouces", 0, 0), "battery": ("Batterie|البطارية|Battery", "5000 mAh", 0, 0),
 "year": ("Année|سنة الصنع|Year", "2015", 1, 1), "power": ("Puissance|القوة|Power", "2,2 kW", 0, 1),
 "hours": ("Heures moteur|ساعات المحرك|Engine hours", "3500", 1, 0), "mileage": ("Kilométrage|عدد الكيلومترات|Mileage", "120000", 1, 0),
 "fuel": ("Carburant|الوقود|Fuel", "Diesel", 0, 0), "voltage": ("Tension|الجهد|Voltage", "400 V", 0, 1),
 "current": ("Courant|التيار|Current", "16 A", 0, 1), "frequency": ("Fréquence|التردد|Frequency", "50 Hz", 0, 0),
 "speed": ("Vitesse|السرعة|Speed", "1500 tr/min", 0, 0), "weight": ("Poids|الوزن|Weight", "25 kg", 0, 0),
 "dimensions": ("Dimensions|الأبعاد|Dimensions", "120 × 60 × 75 cm", 0, 0), "capacity": ("Capacité|السعة|Capacity", "8 kg", 0, 1),
 "material": ("Matière|المادة|Material", "", 0, 0), "color": ("Couleur|اللون|Colour", "", 0, 0), "size": ("Taille|المقاس|Size", "", 0, 0),
 "packaging": ("Conditionnement|التعبئة|Packaging", "Carton de 12", 0, 1), "expiry": ("Date limite|تاريخ الصلاحية|Best before", "06/2028", 0, 0),
 "origin": ("Origine|المصدر|Origin", "Tunisie", 0, 0), "section": ("Section|المقطع|Cross-section", "2,5 mm²", 0, 1),
 "length": ("Longueur|الطول|Length", "100 m", 0, 1), "area": ("Surface|المساحة|Area", "90 m²", 0, 1), "rooms": ("Pièces|عدد الغرف|Rooms", "3", 1, 0),
 "license": ("Licence|الرخصة|Licence", "", 0, 0), "platform": ("Plateforme|المنصة|Platform", "Android", 0, 0),
 "skills": ("Compétences|المهارات|Skills", "", 0, 0), "duration": ("Durée|المدة|Duration", "15 min", 0, 0),
 "languages": ("Langues|اللغات|Languages", "العربية, Français", 0, 0), "availability": ("Disponibilité|التوفر|Availability", "Lun–Ven 9h–17h", 0, 0),
 "vehicle": ("Véhicule|المركبة|Vehicle", "Camionnette", 0, 0), "payload": ("Charge utile|الحمولة|Payload", "1,5 t", 0, 0),
 "zones": ("Zones couvertes|مناطق التغطية|Areas covered", "Tunis, Sousse, Sfax", 0, 0),
 "from": ("Départ|نقطة الانطلاق|From", "", 0, 0), "to": ("Destination|الوجهة|To", "", 0, 0), "date": ("Date souhaitée|التاريخ المطلوب|Wanted date", "", 0, 0),
 "goods": ("Marchandise|نوع البضاعة|Goods", "", 0, 0),
}
GUIDES = {
 "default": ["Vue générale, fond dégagé|صورة عامة بخلفية نظيفة|Full view, clear background", "Autre angle|زاوية أخرى|Another angle", "Détail important|تفصيل مهم|Key detail", "Étiquette ou référence|الملصق أو المرجع|Label or reference", "Défauts visibles|العيوب الظاهرة|Visible defects"],
 "phone": ["Face avant|الواجهة الأمامية|Front", "Arrière|الواجهة الخلفية|Back", "Écran allumé|الشاشة مضاءة|Screen on", "Bordures|الحواف|Edges", "Accessoires|الملحقات|Accessories", "Défauts visibles|العيوب الظاهرة|Visible defects"],
 "pc": ["Vue générale|صورة عامة|Full view", "Écran allumé|الشاشة مضاءة|Screen on", "Clavier|لوحة المفاتيح|Keyboard", "Connecteurs|المنافذ|Ports", "Étiquette du modèle (masquez le n° de série)|ملصق الطراز (أخفِ الرقم التسلسلي)|Model label (hide the serial number)", "Capture des caractéristiques|لقطة للمواصفات|Specs screenshot"],
 "motor": ["Vue générale|صورة عامة|Full view", "Plaque signalétique lisible|لوحة البيانات بوضوح|Readable nameplate", "Bornier|علبة التوصيل|Terminal box", "Fixations|نقاط التثبيت|Mountings", "État extérieur|الحالة الخارجية|Outer condition"],
 "vehicle": ["Vue générale|صورة عامة|Full view", "Moteur|المحرك|Engine", "Pneus|العجلات|Tyres", "Cabine ou intérieur|المقصورة|Cabin", "Compteur|العداد|Meter", "Défauts|العيوب|Defects", "Accessoires|الملحقات|Accessories"],
 "food": ["Emballage|التغليف|Packaging", "Quantité|الكمية|Quantity", "Poids indiqué|الوزن المكتوب|Weight shown", "Conditionnement (carton, palette)|التعبئة (كرتونة، باليت)|Case or pallet", "Dates|التواريخ|Dates"],
}
# id | icône | nom | attributs | guide | sous-catégories (nom [@attributs][#guide])
CATS = [
("agriculture","agriculture","Agriculture|الفلاحة|Agriculture","power,origin","vehicle",[
 "tractors:Tracteurs|جرارات|Tractors@year,power,hours","machines:Machines agricoles|آلات فلاحية|Farm machinery@year,power","parts:Pièces détachées|قطع غيار|Spare parts@origin,material#default","tools:Outils agricoles|أدوات فلاحية|Farm tools@material#default","pumps:Pompes|مضخات|Pumps@power,voltage,capacity#motor","irrigation:Irrigation|الري|Irrigation@material,length#default","seeds:Semences autorisées|بذور مرخصة|Approved seeds@packaging,origin,expiry#food","fertilizer:Engrais autorisés|أسمدة مرخصة|Approved fertiliser@packaging,origin#food","fruits:Fruits|غلال|Fruit@origin,packaging,weight#food","vegetables:Légumes|خضر|Vegetables@origin,packaging,weight#food","harvest:Récoltes|محاصيل|Harvests@origin,weight#food","services:Services agricoles|خدمات فلاحية|Farm services@availability,zones#default"]),
("food","food","Alimentaire|المواد الغذائية|Food","packaging,weight,expiry,origin","food",[
 "grocery:Épicerie|مواد البقالة|Groceries","canned:Conserves|معلبات|Canned food","sardines:Sardines et thon|سردين وتن|Sardines and tuna","oil:Huiles|زيوت|Oils@capacity,packaging,origin,expiry","flour:Farine et semoule|فرينة وسميد|Flour and semolina","sugar:Sucre|سكر|Sugar","fresh:Produits frais|منتجات طازجة|Fresh products","packaged:Produits emballés|منتجات معلبة|Packaged products","drinks:Boissons autorisées|مشروبات|Drinks","horeca:Restaurants et hôtels|تموين المطاعم والنزل|Restaurant and hotel supply"]),
("electricity","electricity","Électricité|الكهرباء|Electrical","voltage,current,power","default",[
 "cables:Câbles|كوابل|Cables@section,length,material","breakers:Disjoncteurs|قواطع|Circuit breakers@current,voltage","contactors:Contacteurs et relais|كونتاكتور ومرحلات|Contactors and relays@current,voltage","supplies:Alimentations|مزودات طاقة|Power supplies","motors:Moteurs électriques|محركات كهربائية|Electric motors@power,voltage,current,frequency,speed#motor","sensors:Capteurs|حساسات|Sensors","cabinets:Armoires électriques|خزائن كهربائية|Electrical cabinets@dimensions","lighting:Éclairage|إنارة|Lighting@power,voltage","measure:Appareils de mesure|أجهزة قياس|Measuring devices","maintenance:Maintenance|صيانة|Maintenance@skills,availability"]),
("electronics","electronics","Électronique|الإلكترونيك|Electronics","voltage,current","default",[
 "boards:Cartes électroniques|بطاقات إلكترونية|Electronic boards","arduino:Arduino et compatibles|أردوينو ومتوافق|Arduino and compatible","raspberry:Raspberry Pi|راسبيري باي|Raspberry Pi@ram,storage","lcd:Écrans LCD|شاشات LCD|LCD displays@screen","components:Composants|مكونات|Components","sensors:Capteurs|حساسات|Sensors","scopes:Oscilloscopes|راسمات إشارة|Oscilloscopes","supplies:Alimentations|مزودات طاقة|Power supplies@voltage,current,power","repair:Réparation électronique|تصليح إلكتروني|Electronic repair@skills,availability","industrial:Équipements industriels|معدات صناعية|Industrial equipment"]),
("industry","industry","Mécanique et industrie|الميكانيك والصناعة|Mechanics and industry","power,dimensions,year","motor",[
 "machines:Machines de production|آلات إنتاج|Production machines@year,power,voltage","bearings:Roulements|رولمان|Bearings@dimensions#default","gearboxes:Réducteurs|مخفضات سرعة|Gearboxes@power,speed","pneumatic:Pneumatique|هوائيات|Pneumatics@dimensions","hydraulic:Hydraulique et vérins|هيدروليك ورافعات|Hydraulics and cylinders@dimensions","compressors:Compresseurs|ضواغط هواء|Compressors@power,capacity","tooling:Outillage|أدوات|Tooling@material#default","parts:Pièces mécaniques|قطع ميكانيكية|Mechanical parts@material,dimensions#default","fixtures:Posages et outillages|قوالب وتجهيزات|Jigs and fixtures@material#default","maintenance:Maintenance|صيانة|Maintenance@skills,availability"]),
("computing","computer","Informatique|الإعلامية|Computing","cpu,ram,storage,gpu,screen","pc",[
 "laptops:PC portable|حاسوب محمول|Laptop","desktops:PC de bureau|حاسوب مكتبي|Desktop PC","servers:Serveurs|خوادم|Servers","monitors:Écrans|شاشات|Monitors@screen,frequency#default","components:Composants PC|مكونات الحاسوب|PC components@capacity,frequency#default","storage:Disques SSD et HDD|أقراص تخزين|SSD and HDD drives@storage#default","networks:Réseaux|شبكات|Networking@speed#default","printers:Imprimantes|طابعات|Printers@color#default","accessories:Accessoires|ملحقات|Accessories@color#default","maintenance:Maintenance|صيانة|Maintenance@skills,availability#default"]),
("phones","phone","Téléphonie|الهواتف|Phones","storage,ram,screen,battery,color","phone",[
 "smartphones:Smartphone|هاتف ذكي|Smartphone","tablets:Tablette|لوحة رقمية|Tablet","screens:Écrans de téléphone|شاشات هواتف|Phone screens@size,color#default","batteries:Batteries|بطاريات|Batteries@battery#default","chargers:Chargeurs|شواحن|Chargers@power#default","accessories:Accessoires|ملحقات|Accessories@color#default","repair:Réparation|تصليح|Repair@skills,availability#default"]),
("audiovisual","tv","Audiovisuel et médias|السمعي البصري|Audio and video","screen,power","default",[
 "tv:Téléviseurs|تلفاز|TVs@screen","box:Android Box|أندرويد بوكس|Android box@ram,storage","receivers:Récepteurs satellite|أجهزة استقبال|Satellite receivers","cameras:Caméras|كاميرات|Cameras","projectors:Projecteurs|أجهزة عرض|Projectors","audio:Audio et micros|صوتيات وميكروفونات|Audio and microphones@power","media:Livres, disques et supports|كتب وأقراص ووسائط|Books, discs and media@languages","editing:Montage et création|مونتاج وإنتاج|Editing and production@skills,availability"]),
("software","software","Applications et logiciels|التطبيقات والبرمجيات|Apps and software","platform,license","default",[
 "android:Applications Android|تطبيقات أندرويد|Android apps","windows:Logiciels Windows|برامج ويندوز|Windows software","web:Applications web|تطبيقات واب|Web apps","erp:ERP et gestion|أنظمة تصرف ERP|ERP and management","industrial:Logiciels industriels|برمجيات صناعية|Industrial software","school:Applications scolaires|تطبيقات مدرسية|School apps","ai:IA et automatisation|ذكاء اصطناعي وأتمتة|AI and automation","custom:Développement sur mesure|تطوير حسب الطلب|Custom development@skills,platform,availability","subscriptions:Licences et abonnements officiels|رخص واشتراكات رسمية|Official licences and subscriptions@platform,license,duration","support:Assistance technique|دعم تقني|Technical support@skills,availability"]),
("games","games","Jeux|الألعاب|Gaming","platform,storage","default",[
 "consoles:Consoles|أجهزة ألعاب|Consoles@storage,color","pc:PC Gaming|حاسوب ألعاب|Gaming PC@cpu,ram,storage,gpu#pc","games:Jeux|ألعاب|Games@platform","controllers:Manettes et accessoires|يدات وملحقات|Controllers and accessories@platform,color","monitors:Écrans gaming|شاشات ألعاب|Gaming monitors@screen,frequency","educational:Jeux éducatifs|ألعاب تعليمية|Educational games"]),
("appliances","appliances","Électroménager|الأجهزة المنزلية|Home appliances","capacity,power,color","default",[
 "fridges:Réfrigérateur|ثلاجة|Fridge","washers:Machine à laver|آلة غسيل|Washing machine","ovens:Four et cuisson|فرن وطبخ|Ovens and cooking","aircon:Climatiseur|مكيف|Air conditioner","vacuums:Aspirateur|مكنسة كهربائية|Vacuum cleaner","parts:Pièces détachées|قطع غيار|Spare parts@origin","repair:Réparation|تصليح|Repair@skills,availability"]),
("wood","wood","Bois et menuiserie|الخشب والنجارة|Wood and joinery","material,dimensions","default",[
 "wood:Bois|خشب|Wood","panels:MDF et panneaux|MDF وألواح|MDF and panels","machines:Machines à bois|آلات النجارة|Woodworking machines@power,year#motor","furniture:Meubles|أثاث|Furniture","cutting:Découpe|قص|Cutting service@availability","custom:Fabrication sur mesure|صنع حسب الطلب|Made to measure@material,availability"]),
("hardware","hardware","Quincaillerie|الخردوات|Hardware","material,dimensions,packaging","default",[
 "screws:Vis et boulons|براغي وصواميل|Screws and bolts","locks:Serrures|أقفال|Locks","hinges:Charnières et poignées|مفصلات ومقابض|Hinges and handles","tools:Outillage à main et électrique|أدوات يدوية وكهربائية|Hand and power tools@power,voltage","paint:Colles et peinture|غراء ودهن|Glue and paint@capacity,color","building:Matériel de bâtiment|مواد البناء|Building materials","industrial:Fournitures industrielles|لوازم صناعية|Industrial supplies"]),
("transport","transport","Transport et logistique|النقل واللوجستيك|Transport and logistics","vehicle,payload,zones,availability","vehicle",[
 "goods:Transport de marchandises|نقل البضائع|Goods transport","parcel:Livraison de colis|توصيل الطرود|Parcel delivery","pallets:Transport de palettes|نقل الباليت|Pallet transport","machines:Transport de machines|نقل الآلات|Machine transport","agricultural:Transport agricole|النقل الفلاحي|Farm transport","moving:Déménagement|نقل الأثاث|House moving","intercity:Entre gouvernorats|بين الولايات|Between governorates","grouping:Groupage|شحن مجمّع|Shared freight"]),
("cars","car","Automobile|السيارات|Cars","year,mileage,fuel,power","vehicle",[
 "cars:Voitures|سيارات|Cars","utility:Utilitaires et camions|شاحنات ونفعيات|Vans and trucks@year,mileage,fuel,payload","motorbikes:Motos|دراجات نارية|Motorbikes@year,mileage","tyres:Pneus et jantes|عجلات وجنوط|Tyres and rims@size#default","parts:Pièces auto|قطع غيار السيارات|Car parts@origin#default","services:Entretien|صيانة|Servicing@skills,availability#default"]),
("home","home","Immobilier|العقارات|Property","area,rooms","default",[
 "sale:Vente|بيع|For sale","rent:Location|كراء|For rent","land:Terrains|أراضي|Land@area","commercial:Locaux commerciaux|محلات تجارية|Commercial premises@area"]),
("textile","textile","Textile et artisanat|النسيج والصناعات التقليدية|Textile and crafts","material,size,color","default",[
 "clothing:Habillement|ملابس|Clothing","shoes:Chaussures|أحذية|Shoes","fabric:Tissus|أقمشة|Fabrics@material,length,color","crafts:Artisanat|صناعات تقليدية|Handicrafts@material,origin","bedding:Linge de maison|مفروشات|Home linen"]),
("office","office","Mobilier et bureau|الأثاث والمكتب|Furniture and office","material,dimensions,color","default",[
 "furniture:Mobilier|أثاث|Furniture","office:Bureautique|معدات مكتبية|Office equipment","school:Fournitures scolaires|لوازم مدرسية|School supplies"]),
("energy","energy","Énergies renouvelables|الطاقات المتجددة|Renewable energy","power,voltage,capacity","default",[
 "solar:Panneaux solaires|ألواح شمسية|Solar panels","inverters:Onduleurs|محولات|Inverters","batteries:Batteries solaires|بطاريات شمسية|Solar batteries","heaters:Chauffe-eau solaire|سخان شمسي|Solar water heaters","installation:Installation|تركيب|Installation@skills,zones,availability"]),
("services","services","Services et formation|الخدمات والتكوين|Services and training","skills,duration,languages,availability","default",[
 "consulting:Conseil|استشارة|Consulting","training:Formation|تكوين|Training","education:Cours|دروس|Lessons","cleaning:Nettoyage|تنظيف|Cleaning@zones,availability","health:Équipements de santé autorisés|معدات صحية مرخصة|Approved health equipment@origin","business:Services professionnels|خدمات مهنية|Professional services"]),
("misc","misc","Divers|متفرقات|Miscellaneous","color,dimensions,weight","default",["other:Autre|أخرى|Other","lots:Lots et déstockage|تصفية ومخزون|Clearance lots"]),
]
def sub(s):
    s, _, guide = s.partition("#"); s, _, attrs = s.partition("@"); i, _, name = s.partition(":")
    d = {"id": i, "name": T(name)}
    if attrs: d["attributes"] = attrs.split(",")
    if guide: d["photoGuide"] = guide
    return d
out = {"version": 2,
 "attributes": [{"id": k, "name": T(n), "hint": h, "numeric": bool(num), "inTitle": bool(t)} for k, (n, h, num, t) in ATTR.items()],
 "photoGuides": {k: [T(x) for x in v] for k, v in GUIDES.items()},
 "categories": [{"id": i, "icon": ic, "name": T(n), "attributes": a.split(","), "photoGuide": g, "subcategories": [sub(x) for x in s]} for i, ic, n, a, g, s in CATS]}
p = pathlib.Path(__file__).resolve().parent.parent / "android/app/src/main/assets/catalog.json"
p.write_text(json.dumps(out, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
print(len(out["categories"]), "catégories,", sum(len(c["subcategories"]) for c in out["categories"]), "sous-catégories")
