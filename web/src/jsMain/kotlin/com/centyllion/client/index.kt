package com.centyllion.client

import com.centyllion.client.page.ShowPage
import com.centyllion.i18n.Locale
import com.centyllion.i18n.Locales
import com.centyllion.expression.IdentifierRules
import kotlinx.browser.document
import kotlinx.browser.window
import org.w3c.dom.HTMLElement
import org.w3c.dom.get

const val contentSelector = ".cent-main"
const val LANGUAGE_KEY = "netbiodynLanguage"
const val LANGUAGE_MODE_KEY = "netbiodynLanguageMode"

fun main() = index()

fun index() {
    console.log("Starting app")

    // creates keycloak instance
    val api = Api(dbUrl = "https://api.centyllion.com")

    val inclusion = loadLanguageSettings()
    Locales.interfacePedagogy = inclusion.interfacePedagogy
    Locales.terminology = inclusion.terminology
    Locales.commands = inclusion.commands
    IdentifierRules.allowUnicode = inclusion.alphabet == "locale"
    val savedLanguage = window.localStorage.getItem(LANGUAGE_KEY)
    val locale = Locales.resolve(savedLanguage ?: window.navigator.language)
    document.documentElement?.setAttribute("lang", locale.name)
    // L'interface reste en LTR : la direction du texte arabe est gérée par le CSS (texte seul).
    document.documentElement?.setAttribute("dir", "ltr")
    val context = BrowserContext(locale, api)
    val page = ShowPage(context)
    showVersion(context.api)

    // replace
    val root = document.querySelector(contentSelector) as HTMLElement
    while (root.hasChildNodes()) root.removeChild(root.childNodes[0]!!)
    root.appendChild(page.root)

    // Les menus déroulants restaient ouverts quand on cliquait ailleurs dans la page : ils
    // masquaient la suite de l'interface. Un clic hors d'un menu ouvert le referme.
    document.addEventListener("click", { event ->
        val target = event.target as? org.w3c.dom.Node ?: return@addEventListener
        val open = document.querySelectorAll(".dropdown.is-active")
        for (i in 0 until open.length) {
            val dropdown = open.item(i) as? org.w3c.dom.Element ?: continue
            if (!dropdown.contains(target)) dropdown.classList.remove("is-active")
        }
    }, true)

    // Champs de saisie : direction du texte seulement, jamais celle de la page.
    document.addEventListener("focusin", { event ->
        val target = event.target as? org.w3c.dom.Element ?: return@addEventListener
        if (target.tagName.equals("INPUT", true) || target.tagName.equals("TEXTAREA", true)) {
            val type = target.getAttribute("type")?.lowercase()
            if (type == null || type !in setOf("checkbox", "radio", "button", "submit", "reset")) {
                target.setAttribute("dir", "auto")
            }
        }
    }, true)

    // toutes les infobulles (boutons, curseurs, interrupteurs) n'apparaissent qu'après deux secondes
    installDelayedTooltips()
}

class BrowserContext(
    override val locale: Locale,
    override val api: Api,
) : AppContext {
    override val hiddenEntityIds = mutableSetOf<Int>()
    override val hiddenFieldIds = mutableSetOf<Int>()
}