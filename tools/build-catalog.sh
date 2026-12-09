#!/usr/bin/env bash
# Construit catalog/index.json et catalog/packages/*.zip à partir de widgets/<id>/.
# Nécessite bash, jq, zip, sha256sum (présents sur les runners GitHub Ubuntu).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
OUT="catalog"
rm -rf "$OUT/packages"
mkdir -p "$OUT/packages"
list="$(mktemp)"
echo '[]' > "$list"

for dir in widgets/*/; do
  dir="${dir%/}"
  id="$(basename "$dir")"
  spec="$dir/widget.json"
  if [ ! -f "$spec" ]; then echo "ignoré : $id (pas de widget.json)"; continue; fi
  if ! [[ "$id" =~ ^[a-z0-9][a-z0-9-]{0,63}$ ]]; then echo "::error::nom de dossier invalide : $id"; exit 1; fi
  if ! jq -e --arg id "$id" '.id == $id and (.root | type == "object")' "$spec" >/dev/null; then
    echo "::error file=$spec::le champ id doit valoir $id et root doit exister"
    exit 1
  fi
  version="$(jq -r '.version // 1' "$spec")"
  pkg="$OUT/packages/$id-$version.zip"

  # Zip reproductible : dates fixes, ordre trié, sans métadonnées système.
  find "$dir" -exec touch -h -d '2020-01-01T00:00:00Z' {} +
  (cd "$dir" && find . -type f ! -name '.*' | sed 's|^\./||' | LC_ALL=C sort | TZ=UTC zip -X -D -q "$ROOT/$pkg" -@)

  sha="$(sha256sum "$pkg" | cut -d' ' -f1)"
  bytes="$(stat -c%s "$pkg")"
  jq --slurpfile s "$spec" --arg pkg "$pkg" --arg sha "$sha" --argjson bytes "$bytes" \
    '. + [ ($s[0] | {id, name: (.name // .id), description: (.description // ""), author: (.author // ""), version: (.version // 1), tags: (.tags // [])})
           + {package: $pkg, sha256: $sha, bytes: $bytes, spec: $s[0]} ]' "$list" > "$list.next"
  mv "$list.next" "$list"
  echo "paquet : $pkg ($bytes octets)"
done

jq '{schema: 1, widgets: sort_by(.name | ascii_downcase)}' "$list" > "$OUT/index.json"
rm -f "$list"
echo "catalogue : $(jq '.widgets | length' "$OUT/index.json") widget(s)"
