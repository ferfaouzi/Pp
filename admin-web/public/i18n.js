// Français et arabe. Chaque ligne : clé | français | arabe.
const T = Object.fromEntries(`
admin|Administration|الإدارة
sign_in|Se connecter|تسجيل الدخول
sign_out|Se déconnecter|تسجيل الخروج
email|Adresse e-mail|البريد الإلكتروني
password|Mot de passe|كلمة المرور
login_help|Le même compte que dans l'application. Il faut un rôle d'administration.|نفس حساب التطبيق. يلزم دور إداري.
not_configured|Cette page n'est pas encore reliée à Supabase. Voir docs/DEPLOYMENT.md.|هذه الصفحة غير مربوطة بـ Supabase بعد. انظر docs/DEPLOYMENT.md.
no_access|Ce compte n'a pas de rôle d'administration.|هذا الحساب ليس له دور إداري.
other_lang|العربية|Français
overview|Vue d'ensemble|نظرة عامة
listings|Annonces|الإعلانات
reports|Signalements|البلاغات
users|Personnes|الأشخاص
orders|Commandes|الطلبات
categories|Catégories|التصنيفات
ads|Publicités|الإشهارات
storage|Photos et quotas|الصور والحصص
settings|Réglages|الإعدادات
roles|Rôles|الأدوار
audit|Journal|السجل
export|Export|التصدير
s_users|personnes|أشخاص
s_new|nouvelles en 7 jours|جدد في 7 أيام
s_active|annonces en ligne|إعلانات منشورة
s_pending|annonces à vérifier|إعلانات للمراجعة
s_reports|signalements ouverts|بلاغات مفتوحة
s_suspended|comptes suspendus|حسابات موقوفة
s_offers|négociations ouvertes|مفاوضات جارية
s_accepted|offres acceptées|عروض مقبولة
s_orders|commandes|طلبات
s_disputes|litiges|نزاعات
s_messages|messages|رسائل
s_ads|publicités en cours|إشهارات جارية
accepted_note|Une offre acceptée est un accord, pas un paiement. TUNISOUM n'encaisse rien.|العرض المقبول اتفاق وليس دفعا. TUNISOUM لا يستلم أي مبلغ.
quotas|Quotas gratuits|الحصص المجانية
q_database|Base de données|قاعدة البيانات
q_storage|Photos|الصور
q_mau|Personnes actives ce mois|أشخاص نشطون هذا الشهر
quota_note|Le volume téléchargé (5 Go par mois) ne se lit pas depuis la base : regardez-le dans Supabase, page « Usage ».|حجم التنزيل (5 غيغا شهريا) لا يُقرأ من القاعدة: راجعه في Supabase، صفحة « Usage ».
level_ok|tranquille|مريح
level_watch|plus de la moitié utilisée|استُعمل أكثر من النصف
level_warn|à surveiller|يجب الانتباه
level_serious|bientôt plein|يقترب من الامتلاء
level_critical|presque plein, agissez maintenant|شبه ممتلئ، تصرّف الآن
alerts_month|Alertes de ce mois|تنبيهات هذا الشهر
h_storage|Place prise par les photos|المساحة المستعملة للصور
h_database|Taille de la base|حجم القاعدة
history_soon|L'historique se remplit d'un point par jour. La courbe apparaît dès le deuxième jour.|يُسجّل السجل نقطة كل يوم. يظهر المنحنى من اليوم الثاني.
as_table|Voir en tableau|عرض كجدول
mb|Mo|ميغا
kb|Ko|كيلو
orphans|Photos inutilisées|صور غير مستعملة
orphans_body|Photos envoyées puis abandonnées depuis plus d'une heure. Les effacer libère de la place, sans toucher aux annonces ni aux conversations.|صور أُرسلت ثم تُركت منذ أكثر من ساعة. حذفها يوفر مساحة دون المساس بالإعلانات أو المحادثات.
clean|Effacer ces photos|احذف هذه الصور
files|fichiers|ملفات
search|Rechercher|بحث
all|Toutes|الكل
f_PENDING|À vérifier|للمراجعة
f_ACTIVE|En ligne|منشورة
f_REJECTED|Refusées|مرفوضة
f_EXPIRED|Expirées|منتهية
paused|En pause|موقوف مؤقتا
promoted|Mise en avant|مميّز
approve|Accepter|قبول
reject|Refuser|رفض
to_review|Remettre à vérifier|إعادة للمراجعة
promote|Mettre en avant|تمييز
promote_body|Gratuit, accordé par l'administration. Aucun paiement n'est enregistré ici.|مجاني، تمنحه الإدارة. لا يُسجّل أي دفع هنا.
days_0|Arrêter|إيقاف
days_7|7 jours|7 أيام
days_15|15 jours|15 يوما
days_30|30 jours|30 يوما
photos_all|Photos et description|الصور والوصف
why_ADVANCE_PAYMENT|demande un paiement à l'avance|يطلب دفعا مسبقا
why_OUTSIDE_LINK|contient un lien|يحتوي رابطا
why_PIRACY|produit peut-être piraté ou interdit|منتج قد يكون مقرصنا أو ممنوعا
why_PHONE_IN_TEXT|numéro de téléphone dans le texte|رقم هاتف في النص
why_DUPLICATE|même annonce déjà publiée|نفس الإعلان منشور من قبل
why_ALL|toutes les annonces sont vérifiées|كل الإعلانات تخضع للمراجعة
why_reported|plusieurs signalements|عدة بلاغات
reason|Raison, visible par la personne|السبب، يراه المعني
resolution|Décision prise|القرار المتخذ
reason_reject_body|L'annonce ne sera plus visible. La personne lit cette raison et peut la corriger.|لن يظهر الإعلان. يقرأ صاحبه السبب ويمكنه التصحيح.
no_listings|Aucune annonce ici.|لا توجد إعلانات هنا.
no_reports|Aucun signalement ouvert.|لا توجد بلاغات مفتوحة.
no_users|Personne ne correspond.|لا أحد مطابق.
no_orders|Aucune commande ici.|لا توجد طلبات هنا.
no_ads|Aucune publicité.|لا توجد إشهارات.
no_audit|Rien dans le journal.|السجل فارغ.
see_listing|Voir l'annonce|عرض الإعلان
see_user|Voir la personne|عرض الشخص
close_report|Clore le signalement|إغلاق البلاغ
by|par|من
about_LISTING|Annonce|إعلان
about_USER|Personne|شخص
r_SCAM|arnaque|احتيال
r_COUNTERFEIT|contrefaçon|تقليد
r_WRONG_PRICE|prix trompeur|سعر مضلل
r_FORBIDDEN|produit interdit|منتج ممنوع
r_OFFENSIVE|contenu choquant|محتوى مسيء
r_OTHER|autre|سبب آخر
suspend|Suspendre|إيقاف الحساب
suspend_body|La personne est déconnectée partout, ne peut plus se connecter, et ses annonces disparaissent. Vous pourrez annuler.|يُخرج الشخص من كل أجهزته ولا يمكنه الدخول وتختفي إعلاناته. يمكنك التراجع.
reactivate|Réactiver|إعادة التفعيل
reactivate_body|La personne pourra se reconnecter et ses annonces reviennent.|يمكن للشخص الدخول من جديد وتعود إعلاناته.
suspended|Suspendu|موقوف
verified|Vérifié|موثّق
verify|Marquer vérifié|توثيق
unverify|Retirer « vérifié »|إلغاء التوثيق
verify_body|À faire seulement après avoir contrôlé l'identité ou la patente de la personne.|فقط بعد التثبت من هوية الشخص أو باتيندته.
role|Rôle|الدور
role_USER|Aucun rôle|بلا دور
role_SUPPORT|Assistance|الدعم
role_MODERATOR|Modération|الإشراف
role_ADMIN|Administration|إدارة
role_SUPERADMIN|Super-administration|إدارة عليا
created|Inscription|التسجيل
last_seen|Dernière connexion|آخر دخول
settle_received|Clore : reçue|إغلاق: مستلمة
settle_cancelled|Clore : annulée|إغلاق: ملغاة
settle_body|Le litige est clos pour les deux personnes. Aucun argent n'est déplacé par TUNISOUM.|يُغلق النزاع للطرفين. لا ينقل TUNISOUM أي مال.
o_PLACED|Passée|مطلوبة
o_CONFIRMED|Confirmée|مؤكدة
o_SHIPPED|Expédiée|مرسلة
o_RECEIVED|Reçue|مستلمة
o_CANCELLED|Annulée|ملغاة
o_DISPUTED|Litige|نزاع
buyer|Acheteur|المشتري
seller|Vendeur|البائع
quantity|Quantité|الكمية
total|Total|المجموع
new_category|Nouvelle catégorie|تصنيف جديد
new_subcategory|Nouvelle sous-catégorie|تصنيف فرعي جديد
edit|Modifier|تعديل
code_id|Code (lettres sans accent, chiffres, _), définitif|الرمز (حروف لاتينية وأرقام و_)، نهائي
name_fr|Nom français|الاسم بالفرنسية
name_ar|Nom arabe|الاسم بالعربية
name_en|Nom anglais|الاسم بالإنجليزية
position|Ordre|الترتيب
hidden|Masquée pour les nouvelles annonces|مخفي للإعلانات الجديدة
hidden_tag|Masquée|مخفي
attributes|Caractéristiques demandées|الخصائص المطلوبة
sub_count|sous-catégories|تصنيفات فرعية
new_ad|Nouvelle publicité|إشهار جديد
ad_note|Dans l'application, chaque publicité porte la mention « Publicité ». L'encaissement se fait hors de TUNISOUM.|في التطبيق يحمل كل إشهار عبارة « إشهار ». الدفع يتم خارج TUNISOUM.
title|Titre|العنوان
text|Texte|النص
link|Lien (https://…), facultatif|رابط (https://…)، اختياري
picture|Image, facultative|صورة، اختيارية
category|Catégorie|التصنيف
region|Gouvernorat|الولاية
everywhere|Partout|في كل مكان
starts|Début|البداية
ends|Fin|النهاية
active|Active|نشط
stopped|Arrêtée|متوقف
running|En cours|جارٍ
planned|Prévue|مبرمج
over|Terminée|انتهى
views|vues|مشاهدات
clicks|clics|نقرات
stop|Arrêter|إيقاف
restart|Relancer|إعادة التشغيل
e_webp|Ce navigateur ne sait pas préparer l'image. Utilisez Chrome, Edge ou Firefox.|هذا المتصفح لا يستطيع تجهيز الصورة. استعمل Chrome أو Edge أو Firefox.
set_announcement|Message affiché à tous dans l'application (vide : aucun)|رسالة تظهر للجميع في التطبيق (فارغة: لا شيء)
set_moderate_all|Vérifier chaque annonce avant publication|مراجعة كل إعلان قبل نشره
set_video_enabled|Autoriser les vidéos (déconseillé sur l'offre gratuite)|السماح بالفيديو (غير منصوح به في العرض المجاني)
set_listing_days|Durée de publication, en jours|مدة النشر بالأيام
set_max_listings|Annonces en ligne par personne|عدد الإعلانات لكل شخص
set_max_photos|Photos par annonce|عدد الصور لكل إعلان
set_photo_side|Plus grand côté des photos, en pixels|أكبر ضلع للصور بالبكسل
set_photo_quality|Qualité des photos (40 à 95)|جودة الصور (40 إلى 95)
set_photo_max_kb|Poids maximal d'une photo, en Ko|الحجم الأقصى للصورة بالكيلو
set_quota_database_mb|Quota de la base, en Mo|حصة القاعدة بالميغا
set_quota_storage_mb|Quota des photos, en Mo|حصة الصور بالميغا
set_quota_mau|Quota de personnes actives par mois|حصة الأشخاص النشطين شهريا
set_quota_help|Ces quotas servent aux alertes. Mettez les valeurs affichées par Supabase pour votre offre.|تُستعمل هذه الحصص للتنبيهات. ضع القيم التي يعرضها Supabase لعرضك.
video_note|La version actuelle de l'application garde les vidéos sur le téléphone : ce réglage prépare une suite, il n'envoie rien.|النسخة الحالية تُبقي الفيديو على الهاتف: هذا الإعداد يهيّئ لما بعد ولا يرسل شيئا.
roles_help|Ce que chaque rôle peut faire. Les rôles se donnent dans « Personnes ». La super-administration peut tout faire.|ما يستطيعه كل دور. تُمنح الأدوار من « الأشخاص ». الإدارة العليا تستطيع كل شيء.
p_STATS|Voir la vue d'ensemble|رؤية النظرة العامة
p_LISTINGS_READ|Voir les annonces|رؤية الإعلانات
p_USERS_READ|Voir les personnes et leur e-mail|رؤية الأشخاص وبريدهم
p_REPORTS|Traiter les signalements|معالجة البلاغات
p_LISTINGS_MODERATE|Accepter ou refuser une annonce|قبول أو رفض إعلان
p_USERS_SUSPEND|Suspendre une personne|إيقاف شخص
p_LISTINGS_PROMOTE|Mettre une annonce en avant|تمييز إعلان
p_USERS_VERIFY|Donner la mention « vérifié »|منح صفة « موثّق »
p_ORDERS|Voir les commandes, régler les litiges|رؤية الطلبات وحل النزاعات
p_AUDIT|Lire le journal|قراءة السجل
p_EXPORT|Exporter|التصدير
p_CATEGORIES|Modifier les catégories|تعديل التصنيفات
p_ADS|Gérer les publicités|إدارة الإشهارات
p_SETTINGS|Modifier les réglages, effacer les photos inutilisées|تعديل الإعدادات وحذف الصور غير المستعملة
when|Quand|متى
who|Qui|من
what|Action|العملية
details|Détails|التفاصيل
export_help|Fichiers CSV pour un tableur. Les numéros, les adresses e-mail, les adresses de livraison et les messages privés n'y figurent jamais. Chaque export est noté dans le journal.|ملفات CSV لجدول حسابات. لا تتضمن أبدا الأرقام أو البريد أو عناوين التسليم أو الرسائل. كل تصدير يُسجّل.
no_rows|Rien à exporter.|لا شيء للتصدير.
save|Enregistrer|حفظ
cancel|Annuler|إلغاء
confirm|Confirmer|تأكيد
done|C'est fait.|تم.
previous|Précédent|السابق
next|Suivant|التالي
page|page|صفحة
refresh|Actualiser|تحديث
none|Aucun|لا شيء
e_offline|Pas de réponse du serveur. Rien n'a été modifié ; vérifiez la connexion et réessayez.|لا رد من الخادم. لم يتغير شيء؛ تثبت من الاتصال وأعد المحاولة.
e_signed_out|Session terminée. Reconnectez-vous.|انتهت الجلسة. سجّل الدخول من جديد.
e_invalid_credentials|Adresse e-mail ou mot de passe incorrect.|البريد أو كلمة المرور خاطئة.
e_user_banned|Ce compte est suspendu.|هذا الحساب موقوف.
e_blocked|Ce compte est suspendu.|هذا الحساب موقوف.
e_over_request_rate_limit|Trop d'essais. Attendez quelques minutes.|محاولات كثيرة. انتظر بضع دقائق.
e_too_many_requests|Trop d'essais. Attendez quelques minutes.|محاولات كثيرة. انتظر بضع دقائق.
e_forbidden|Votre rôle ne permet pas cette action.|دورك لا يسمح بهذا.
e_not_found|Introuvable, ou déjà traité par quelqu'un d'autre.|غير موجود أو عالجه شخص آخر.
e_reason_required|Écrivez une raison.|اكتب سببا.
e_invalid|Une valeur n'est pas acceptée|قيمة غير مقبولة
e_server|Le serveur a répondu par une erreur. Réessayez.|رد الخادم بخطأ. أعد المحاولة.
`.trim().split("\n").map((l) => { const [k, fr, ar] = l.split("|"); return [k, { fr, ar }]; }));

export let lang = localStorage.getItem("lang") ?? (navigator.language.startsWith("ar") ? "ar" : "fr");
export const rtl = () => lang === "ar";
export function setLang(l) { lang = l; localStorage.setItem("lang", l); apply(); }
export function apply() { document.documentElement.lang = lang; document.documentElement.dir = rtl() ? "rtl" : "ltr"; document.title = `TUNISOUM · ${t("admin")}`; }
export const known = (k) => k in T;
export const t = (k) => T[k]?.[lang] ?? k;
export const failure = (e) => (e?.code ? (known(`e_${e.code}`) ? t(`e_${e.code}`) + (e.code === "invalid" && e.details ? (rtl() ? ": " : " : ") + (known(`set_${e.details}`) ? t(`set_${e.details}`) : e.details) : "") : t("e_server")) : (console.error(e), t("e_server")));
