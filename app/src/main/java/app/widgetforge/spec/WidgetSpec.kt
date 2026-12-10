package app.widgetforge.spec

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Fond d'un widget ou d'un bloc. type = color | gradient | none */
@Serializable
data class Background(
    val type: String = "color",
    val color: String? = null,
    val colors: List<String> = emptyList(),
    val angle: Float = 135f,
    /** Texte en filigrane dessiné dans le fond (ex. jour de la semaine à la verticale : type vtext). */
    val watermark: Node? = null,
)

/** Taille de conception (dp). Le rendu est mis à l'échelle selon la taille réelle du widget. */
@Serializable
data class Design(
    val width: Float = 320f,
    val height: Float = 160f,
)

/**
 * Élément de mise en page.
 * type = column | row | box | text | clock | date | progress | image | spacer
 */
@Serializable
data class Node(
    val type: String,
    val children: List<Node> = emptyList(),
    val text: String? = null,
    val format: String? = null,
    val size: Float = 14f,
    val color: String? = null,
    val weight: String? = null,
    val font: String? = null,
    val align: String? = null,
    val valign: String? = null,
    val spacing: Float = 0f,
    val source: String? = null,
    val track: String? = null,
    val src: String? = null,
    val width: Float? = null,
    val height: Float? = null,
    val padding: Float? = null,
    val background: Background? = null,
    val radius: Float? = null,
    val fill: Boolean = false,
    val maxLines: Int? = null,
    /** Action au toucher de cet élément (voir WidgetSpec.tap) + refresh, counter:+1, counter:-1, counter:reset, counter:set:N */
    val tap: String? = null,
    val upper: Boolean = false,
    /** Valeur maximale pour progress source=counter. */
    val max: Float? = null,
    /** hourly : nombre de créneaux et pas en heures. */
    val count: Int = 6,
    val step: Int = 1,
    /** sunarc : affiche les heures de lever et de coucher sous la courbe. */
    val labels: Boolean = false,
    /** icon : weather (selon la météo), clock, sun, moon, cloud, rain, snow, storm, fog. */
    val name: String? = null,
    /** dots : grille de points allumés selon la progression de source (halfday, day, hour…). */
    val cols: Int = 6,
    val rows: Int = 4,
)

@Serializable
data class WidgetSpec(
    val id: String,
    val name: String = id,
    val description: String = "",
    val author: String = "",
    val version: Int = 1,
    val tags: List<String> = emptyList(),
    val design: Design = Design(),
    val background: Background = Background(type = "color", color = "#E6101418"),
    val radius: Float = 24f,
    val padding: Float = 16f,
    val tap: String = "app",
    /** "daily" : le compteur repart de zéro chaque jour. */
    val counterReset: String? = null,
    val root: Node,
) {
    /** Vrai si le widget affiche des données qui doivent être rafraîchies périodiquement. */
    val needsRefresh: Boolean get() = root.isDynamic()

    /** Vrai si le widget affiche la météo ou le soleil. */
    val usesWeather: Boolean get() = root.isWeather()
}

private val WEATHER_TOKENS = listOf("{temp", "{city", "{weather", "{sunrise", "{sunset", "{daylight", "{feels", "{humidity", "{wind", "{tmin", "{tmax")

private fun Node.isDynamic(): Boolean =
    type == "progress" || type == "vtext" || type == "dots" || type == "icon" || type == "sunarc" || type == "hourly" || (text?.contains('{') == true) || children.any { it.isDynamic() }

private fun Node.isWeather(): Boolean =
    type == "sunarc" || type == "hourly" || (type == "icon" && name == "weather") || WEATHER_TOKENS.any { text?.contains(it) == true } || children.any { it.isWeather() }

@Serializable
data class CatalogEntry(
    val id: String,
    val name: String = id,
    val description: String = "",
    val author: String = "",
    val version: Int = 1,
    val tags: List<String> = emptyList(),
    @SerialName("package") val pkg: String,
    val sha256: String,
    val bytes: Long = 0,
    val spec: WidgetSpec? = null,
)

@Serializable
data class CatalogIndex(
    val schema: Int = 1,
    val widgets: List<CatalogEntry> = emptyList(),
)

object SpecJson {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }
}
