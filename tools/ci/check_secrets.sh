#!/usr/bin/env bash
# Refuse les clés et coffres dans le dépôt, qui est public.
set -uo pipefail; bad=0
git ls-files | grep -E '\.(jks|keystore|p12|pfx|pem)$|google-services\.json$|local\.properties$|(^|/)\.env$|mot-de-passe' && { echo "::error::Fichier secret dans le dépôt"; bad=1; }
git grep -nIE 'sb_secret_[A-Za-z0-9_-]{20,}|sbp_[A-Za-z0-9_]{30,}|eyJ[A-Za-z0-9_-]{15,}\.eyJ[A-Za-z0-9_-]{20,}\.|AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_-]{35}|-----BEGIN [A-Z ]*PRIVATE KEY|postgres(ql)?://[^:@ ]+:[^@ ]+@[a-z0-9.-]*supabase' -- . && { echo "::error::Clé secrète dans le dépôt"; bad=1; }
[ $bad = 0 ] && echo "Aucun secret trouvé"; exit $bad
