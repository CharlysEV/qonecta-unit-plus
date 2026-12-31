package com.andrerinas.openheadunit.utils

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

/**
 * Aviso legal y exención de responsabilidad común a todo Qonecta Unit (CORE y Extended).
 * Se muestra una sola vez al primer inicio con aceptación explícita y puede consultarse
 * en cualquier momento desde Ajustes / Acerca de.
 */
object LegalDisclaimer {

    private fun langCode(context: Context): String {
        val pref = runCatching { Settings(context).appLanguage }.getOrNull().orEmpty().lowercase(Locale.ROOT)
        val raw = if (pref.isNotBlank() && pref != "system" && pref != "auto") pref
        else Locale.getDefault().toLanguageTag().lowercase(Locale.ROOT)
        val traditional = listOf("tw", "hk", "mo", "hant").any { raw.contains(it) }
        return when {
            raw.startsWith("es") -> "es"
            raw.startsWith("de") -> "de"
            raw.startsWith("it") -> "it"
            raw.startsWith("pt") -> "pt"
            raw.startsWith("zh") && !traditional -> "zh"
            raw.startsWith("fr") -> "fr"
            else -> "en"
        }
    }

    fun title(context: Context): String = when (langCode(context)) {
        "es" -> "Aviso legal y uso experimental"
        "de" -> "Rechtlicher Hinweis & Haftungsausschluss"
        "it" -> "Avviso legale ed esclusione di responsabilità"
        "pt" -> "Aviso legal e uso experimental"
        "zh" -> "法律声明与实验性使用"
        "fr" -> "Mentions légales et usage expérimental"
        else -> "Legal Disclaimer & Experimental Use"
    }

    fun shortSummary(context: Context): String = when (langCode(context)) {
        "es" -> "Proyecto independiente, gratuito, open-source y experimental sin relación con Leapmotor, Stellantis, Google ni Apple. Uso bajo tu propia responsabilidad."
        "de" -> "Unabhängiges, kostenloses, experimentelles Open-Source-Projekt ohne Verbindung zu Leapmotor, Stellantis, Google oder Apple. Nutzung auf eigenes Risiko."
        "it" -> "Progetto indipendente, gratuito, open-source e sperimentale non affiliato a Leapmotor, Stellantis, Google o Apple. Uso a proprio rischio."
        "pt" -> "Projeto independente, gratuito, open-source e experimental sem relação com Leapmotor, Stellantis, Google ou Apple. Uso sob sua responsabilidade."
        "zh" -> "独立、免费、开源的实验性项目，与零跑（Leapmotor）、Stellantis、Google 和 Apple 均无关联。使用风险自负。"
        "fr" -> "Projet indépendant, gratuit, open source et expérimental, sans lien avec Leapmotor, Stellantis, Google ni Apple. Utilisation à vos propres risques."
        else -> "Independent, free, open-source, experimental project with no affiliation to Leapmotor, Stellantis, Google, or Apple. Use at your own risk."
    }

    fun fullText(context: Context): String = when (langCode(context)) {
        "es" -> """
Qonecta Unit (CORE y Extended) y Qonecta Companion son aplicaciones gratuitas, independientes, de código abierto y carácter experimental desarrolladas por la comunidad.

• Sin afiliación oficial: este proyecto NO tiene ninguna relación, patrocinio, autorización ni respaldo de Leapmotor, Stellantis, Google ni Apple. Todas las marcas mencionadas pertenecen a sus respectivos propietarios.

• Sin garantía ni responsabilidad: este software se entrega «tal cual» (AS IS), sin garantías de ningún tipo. El autor y los colaboradores no se hacen responsables de ningún desperfecto, mal funcionamiento, pérdida de garantía, sanción o daño directo o indirecto derivado de su instalación o uso.

• Decisión y criterio propio: al continuar confirmas que instalas y utilizas estas aplicaciones voluntariamente bajo tu propio criterio y exclusiva responsabilidad, respetando siempre las normas de tráfico y sin manipular ajustes mientras conduces.
        """.trimIndent()
        "de" -> """
Qonecta Unit (CORE & Extended) und Qonecta Companion sind kostenlose, unabhängige, experimentelle Open-Source-Community-Apps.

• Keine offizielle Verbindung: Dieses Projekt steht in keinerlei Verbindung zu Leapmotor, Stellantis, Google oder Apple und wird von diesen weder unterstützt noch autorisiert. Alle Marken gehören ihren jeweiligen Eigentümern.

• Keine Gewährleistung / Haftung: Die Software wird „wie besehen“ (AS IS) ohne jede Garantie bereitgestellt. Autor und Mitwirkende übernehmen keinerlei Haftung für Schäden, Fehlfunktionen, Garantieverluste oder sonstige Folgen durch Installation oder Nutzung.

• Eigenverantwortung: Mit dem Fortfahren bestätigst du, dass du diese Apps freiwillig nach eigenem Ermessen und auf eigenes Risiko verwendest und stets die Verkehrsregeln beachtest.
        """.trimIndent()
        "it" -> """
Qonecta Unit (CORE ed Extended) e Qonecta Companion sono app comunitarie gratuite, indipendenti, open-source e sperimentali.

• Nessuna affiliazione ufficiale: questo progetto NON è affiliato, sponsorizzato, autorizzato né approvato da Leapmotor, Stellantis, Google o Apple. Tutti i marchi appartengono ai rispettivi proprietari.

• Esclusione di garanzia e responsabilità: il software è fornito «così com'è» (AS IS) senza garanzie di alcun tipo. L'autore e i collaboratori non rispondono di eventuali danni, malfunzionamenti o perdita di garanzia derivanti dall'installazione o dall'uso.

• Responsabilità dell'utente: continuando confermi di installare e utilizzare queste app volontariamente, a tua discrezione ed esclusiva responsabilità, rispettando sempre il codice della strada.
        """.trimIndent()
        "pt" -> """
Qonecta Unit (CORE e Extended) e Qonecta Companion são aplicações comunitárias gratuitas, independentes, de código aberto e experimentais.

• Sem afiliação oficial: este projeto NÃO tem qualquer ligação, patrocínio, autorização ou aprovação da Leapmotor, Stellantis, Google ou Apple. Todas as marcas pertencem aos respetivos proprietários.

• Sem garantia nem responsabilidade: o software é fornecido «tal como está» (AS IS), sem garantias de qualquer tipo. O autor e colaboradores não se responsabilizam por quaisquer danos, avarias ou perda de garantia resultantes da sua instalação ou utilização.

• Critério e responsabilidade próprios: ao continuar confirmas que instalas e utilizas estas aplicações voluntariamente sob o teu próprio critério e exclusiva responsabilidade, cumprindo sempre o código da estrada.
        """.trimIndent()
        "zh" -> """
Qonecta Unit（CORE 与 Extended）和 Qonecta Companion 是由社区开发的免费、独立、开源的实验性应用。

• 无官方关联：本项目与零跑（Leapmotor）、Stellantis、Google 和 Apple 没有任何关联，也未获得其赞助、授权或认可。文中提及的所有商标均归各自所有者所有。

• 无担保、不承担责任：本软件按“原样”（AS IS）提供，不附带任何形式的担保。作者和贡献者对因安装或使用本软件而造成的任何损坏、故障、保修影响或直接、间接损失概不负责。

• 自行判断、自负其责：继续即表示你确认自愿安装并使用这些应用，自行判断并独自承担全部风险，始终遵守交通法规，切勿在驾驶时调整设置。
        """.trimIndent()
        "fr" -> """
Qonecta Unit (CORE et Extended) et Qonecta Companion sont des applications communautaires gratuites, indépendantes, open source et expérimentales.

• Aucun lien officiel : ce projet n'a AUCUN lien avec Leapmotor, Stellantis, Google ou Apple, qui ne le parrainent, ne l'autorisent ni ne le soutiennent. Toutes les marques citées appartiennent à leurs propriétaires respectifs.

• Aucune garantie ni responsabilité : ce logiciel est fourni « en l'état » (AS IS), sans garantie d'aucune sorte. L'auteur et les contributeurs déclinent toute responsabilité pour tout dommage, dysfonctionnement, perte de garantie, sanction ou préjudice direct ou indirect résultant de son installation ou de son utilisation.

• Votre décision, sous votre responsabilité : en continuant, vous confirmez installer et utiliser ces applications de votre plein gré, selon votre propre jugement et sous votre seule responsabilité, en respectant toujours le code de la route et sans modifier de réglages en conduisant.
        """.trimIndent()
        else -> """
Qonecta Unit (CORE & Extended) and Qonecta Companion are free, independent, open-source, experimental community apps.

• No official affiliation: this project is NOT affiliated with, sponsored, authorized, or endorsed in any way by Leapmotor, Stellantis, Google, or Apple. All trademarks belong to their respective owners.

• No warranty or liability: this software is provided "AS IS" without warranty of any kind. The author and contributors accept no liability for any damage, malfunction, warranty impact, or direct or indirect loss arising from its installation or use.

• Sole responsibility: by continuing you acknowledge that you install and use these apps voluntarily at your own discretion and sole risk, always obeying traffic laws and never adjusting settings while driving.
        """.trimIndent()
    }

    fun acceptButtonLabel(context: Context): String = when (langCode(context)) {
        "es" -> "Entiendo y acepto"
        "de" -> "Verstanden & akzeptieren"
        "it" -> "Ho capito e accetto"
        "pt" -> "Entendo e aceito"
        "zh" -> "我已了解并接受"
        "fr" -> "J'ai compris et j'accepte"
        else -> "I understand and accept"
    }

    fun closeButtonLabel(context: Context): String = when (langCode(context)) {
        "es" -> "Cerrar"
        "de" -> "Schließen"
        "it" -> "Chiudi"
        "pt" -> "Fechar"
        "zh" -> "关闭"
        "fr" -> "Fermer"
        else -> "Close"
    }

    fun showIfNeeded(activity: Activity) {
        val settings = Settings(activity)
        if (settings.legalDisclaimerAccepted) return
        showDialog(activity, requireAcceptance = true) {
            settings.legalDisclaimerAccepted = true
        }
    }

    fun showDialog(context: Context, requireAcceptance: Boolean = false, onAccepted: (() -> Unit)? = null) {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(22), dp(24), dp(20))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(0xFF101927.toInt())
                setStroke(dp(2).coerceAtLeast(2), 0xFFFFB547.toInt())
            }
        }

        card.addView(
            TextView(context).apply {
                text = "⚠️  ${title(context)}"
                setTextColor(0xFFFFD68A.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            },
        )

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
        }
        scroll.addView(
            TextView(context).apply {
                text = fullText(context)
                setTextColor(0xFFEAF2F7.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                setLineSpacing(dp(3).toFloat(), 1.12f)
            },
        )
        card.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ).apply {
                topMargin = dp(12)
                bottomMargin = dp(16)
            },
        )

        var dialogRef: AlertDialog? = null
        val btn = TextView(context).apply {
            text = if (requireAcceptance) "✓  ${acceptButtonLabel(context)}" else closeButtonLabel(context)
            gravity = Gravity.CENTER
            setTextColor(0xFF041512.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setPadding(dp(18), dp(13), dp(18), dp(13))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(0xFF00E5C7.toInt())
            }
            isClickable = true
            setOnClickListener {
                onAccepted?.invoke()
                dialogRef?.dismiss()
            }
        }
        card.addView(
            btn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )

        val dialog = AlertDialog.Builder(context)
            .setView(card)
            .setCancelable(!requireAcceptance)
            .create()
        dialogRef = dialog
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.setCanceledOnTouchOutside(!requireAcceptance)
        dialog.show()
    }
}
