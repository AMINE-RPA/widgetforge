# WidgetForge

Application Android de **widgets personnalisés** pour l'écran d'accueil. Elle sert de navigateur pour le catalogue de widgets
publié dans ce dépôt GitHub : on parcourt, on installe, on met à jour, on supprime. Le paquet téléchargé est
**effacé juste après l'installation** : il ne reste sur le téléphone que le contenu du widget, quelques kilo-octets.

## Installer l'app

1. Ouvrez la page [Releases](../../releases/latest) depuis le téléphone et téléchargez `WidgetForge.apk`.
2. Ouvrez le fichier et autorisez l'installation depuis votre navigateur si Android le demande.
3. Dans l'app : onglet **Catalogue**, touchez **Installer**, puis **Placer** dans l'onglet **Installés**.
   Vous pouvez aussi faire un appui long sur l'écran d'accueil → Widgets → WidgetForge.

## Pourquoi Kotlin + Jetpack Glance (et pas React)

Les widgets d'écran d'accueil Android ne peuvent pas être affichés par React ou React Native : le lanceur n'accepte
que des `RemoteViews` natives. L'app est donc en Kotlin, avec **Jetpack Glance** pour les widgets et **Jetpack Compose**
pour l'interface. Résultat :

- APK léger, aucun moteur JavaScript embarqué ;
- horloges et dates en `TextClock` natif, mises à jour par le système à la seconde près, sans réveiller l'app ;
- rafraîchissement toutes les 15 min **uniquement** si un widget placé affiche des données dynamiques (batterie, progression…) ;
- widgets redimensionnables : le contenu s'adapte automatiquement à la taille.

## Fonctionnement du catalogue

```
widgets/<id>/widget.json      ← sources des widgets (vous les modifiez)
widgets/<id>/*.png            ← images éventuelles
catalog/index.json            ← généré par GitHub Actions
catalog/packages/<id>-<v>.zip ← généré par GitHub Actions
```

À chaque push qui touche `widgets/`, le workflow **Catalogue de widgets** recrée les paquets zip, calcule leur
SHA-256 et publie `catalog/index.json`. L'app télécharge ce fichier, affiche des aperçus en direct, puis
télécharge le zip choisi, vérifie son empreinte, le décompresse et le supprime.

Pour publier un nouveau widget : créez `widgets/mon-widget/widget.json`, puis faites un commit et un push. Pour une mise à jour,
augmentez `version` : l'app affichera **Mettre à jour**.

À chaque push qui touche `app/`, le workflow **APK Android** compile l'app et publie une nouvelle Release.

## Format `widget.json`

```json
{
  "id": "mon-widget",
  "name": "Mon widget",
  "description": "…",
  "author": "moi",
  "version": 1,
  "design": { "width": 320, "height": 160 },
  "background": { "type": "gradient", "colors": ["#6A11CB", "#2575FC"], "angle": 135 },
  "radius": 28,
  "padding": 20,
  "tap": "clock",
  "root": { "type": "column", "children": [ … ] }
}
```

| Champ | Valeurs |
|---|---|
| `id` | nom du dossier, minuscules, chiffres et `-` uniquement |
| `design` | taille de conception en dp. Tout est mis à l'échelle selon la taille réelle du widget |
| `background.type` | `color` (`color`), `gradient` (`colors`, `angle` en degrés, 0 = vers le haut), `glass` (verre dépoli : fond d'écran flouté + voile `colors` translucide, `blur` pour le site), `none` |
| `tap` | `app`, `config` (changer de widget), `clock`, `calendar`, `none`, ou une URL `https://…` |

### Éléments (`type`)

| Type | Rôle | Attributs principaux |
|---|---|---|
| `column`, `row` | empilement vertical / horizontal (10 enfants max) | `align` (start/center/end), `valign` (top/center/bottom), `spacing`, `children` |
| `box` | superposition | `align`, `valign`, `children` |
| `text` | texte, avec données dynamiques | `text`, `size`, `color`, `weight`, `font`, `maxLines` |
| `clock` / `date` | heure / date natives (`TextClock`) | `format` (ex. `HH:mm`, `EEEE d MMMM`), `size`, `color`, `weight`, `font` |
| `progress` | barre de progression | `source` (day/week/month/year/battery), `height`, `color`, `track` |
| `image` | image du paquet | `src` (ex. `logo.png`), `width`, `height` |
| `spacer` | espace | `size`, ou `fill: true` pour occuper l'espace restant |
| `sunarc` | course du soleil sur 24 h (lever, coucher, position actuelle) | `height`, `color`, `track`, `labels: true` + `size` pour afficher les heures |
| `hourly` | prévisions heure par heure (heure, icône, température) | `count` (1-8), `step` (heures), `size`, `font`, `color`, `track` |

Attributs communs : `width`, `height`, `padding`, `background` (couleur), `radius`, `fill` (prend la place restante dans une ligne ou une colonne),
`tap` (action au toucher de cet élément), `upper` (texte en majuscules).

### Interactions (`tap`)

Sur le widget entier ou sur n'importe quel élément :
`app`, `config`, `clock` (Horloge du téléphone), `weather` (app Météo du téléphone), `calendar`, une URL, `refresh` (actualise la météo),
`counter:+1`, `counter:-1`, `counter:reset`, `counter:set:5`. Le compteur s'affiche avec `{counter}` ou une barre
`progress` avec `source: "counter"` et `max`. Ajoutez `"counterReset": "daily"` au widget pour le remettre à zéro chaque jour.

### Météo

L'heure vient toujours de l'horloge du téléphone. Pour la météo, à l'installation d'un widget météo, l'app propose
**Ma position** (comme l'app Météo du téléphone) ou **une ville** choisie dans WidgetForge. Le choix se change dans ⚙ Réglages. Données [Open-Meteo](https://open-meteo.com), gratuites et sans clé. Elles sont actualisées toutes les 30 min, et seulement si un widget placé les affiche.
Jetons : `{temp}` `{feels}` `{humidity}` `{wind}` `{weatherIcon}` `{weather}` `{city}` `{sunrise}` `{sunset}` `{daylight}` `{daylightH}` `{daylightM}`.

## Site

Le dossier `docs/` est publié sur GitHub Pages. Le site charge le catalogue, anime les widgets en direct, rend les interactions utilisables
(compteurs, actualisation) et propose une page **Télécharger** pour l'APK.

- `weight` : `thin`, `light`, `normal`, `medium`, `bold`, `black`
- `font` : `sans`, `serif`, `mono`, `condensed`, `cursive`
- Couleurs : `#RRGGBB` ou `#AARRGGBB` (alpha en premier)

### Données dynamiques dans `text`

`{battery}` · `{day%}` `{week%}` `{month%}` `{year%}` · `{daysUntil:12-25}` (date annuelle) ou `{daysUntil:2027-06-01}` ·
`{daysLeftYear}` · `{dayOfYear}` · `{week}` · `{year}` · `{greeting}` (Bonjour / Bon après-midi / Bonsoir / Bonne nuit)

## Compiler soi-même

Ouvrez le dossier dans Android Studio et lancez `app`, ou exécutez `gradle :app:assembleRelease` avec JDK 17 et le SDK Android.
Sans clé de signature, l'APK de release est signé avec la clé de debug.

Signature stable (recommandée pour pouvoir mettre à jour l'app sans la désinstaller) : définissez les secrets du dépôt
`SIGNING_KEYSTORE_BASE64` (fichier .p12 en base64), `SIGNING_STORE_PASSWORD` et `SIGNING_KEY_ALIAS`.
