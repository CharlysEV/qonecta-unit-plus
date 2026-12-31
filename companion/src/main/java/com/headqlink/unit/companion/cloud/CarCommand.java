package com.headqlink.unit.companion.cloud;


import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Una orden al coche por la nube de Leapmotor (widget «Coche» y voz): cerrar, abrir, maletero, clima, desempañar,
 * apagar el clima, localizar y desbloquear el cable de carga. Los cmdId y cuerpos son los documentados por
 * leapmotor-api (markoceri, AGPL-3.0, docs/api.md «Remote Commands»); el del cable, por leapmotor-ha (kerniger, MIT).
 * Abrir el coche, el maletero y soltar el cable piden confirmación (por si la voz entiende mal).
 */
final class CarCommand {
    enum Kind { LOCK, UNLOCK, TRUNK_OPEN, TRUNK_CLOSE, CLIMATE_ON, CLIMATE_OFF, DEFROST, FIND, CABLE_UNLOCK, WINDOWS_OPEN, WINDOWS_CLOSE }

    /** Clima: automático (el coche decide), frío o calefacción. */
    enum Mode { AUTO, COLD, HEAT }

    static final int TEMP_MIN = 18;
    static final int TEMP_MAX = 32;
    static final int TEMP_DEFAULT = 22;
    /** Ventanillas: apertura pedida (%), por defecto ventilar. */
    static final int VENT_PCT = 20;

    final Kind kind;
    /** Clima: la temperatura pedida (°C). */
    final int tempC;
    /** Clima: el modo. */
    final Mode mode;
    /** Ventanillas: cuánto abrir (%), 0-100. */
    final int openPct;

    CarCommand(Kind kind) {
        this(kind, TEMP_DEFAULT, Mode.AUTO);
    }

    CarCommand(Kind kind, int tempC) {
        this(kind, tempC, Mode.AUTO);
    }

    CarCommand(Kind kind, int tempC, Mode mode) {
        this(kind, tempC, mode, VENT_PCT);
    }

    CarCommand(Kind kind, int tempC, Mode mode, int openPct) {
        this.kind = kind;
        this.openPct = Math.max(10, Math.min(100, openPct));
        this.tempC = Math.max(TEMP_MIN, Math.min(TEMP_MAX, tempC));
        this.mode = mode == null ? Mode.AUTO : mode;
    }

    /** Lo que se abre pide un toque de confirmación. */
    boolean needsConfirm() {
        return kind == Kind.UNLOCK || kind == Kind.TRUNK_OPEN || kind == Kind.CABLE_UNLOCK || kind == Kind.WINDOWS_OPEN;
    }

    String cmdId() {
        switch (kind) {
            case LOCK:
            case UNLOCK:
                return LeapApi.CMD_LOCK;
            case TRUNK_OPEN:
            case TRUNK_CLOSE:
                return LeapApi.CMD_TRUNK;
            case FIND:
                return LeapApi.CMD_FIND;
            case CABLE_UNLOCK:
                return LeapApi.CMD_CHARGE_CABLE;
            case WINDOWS_OPEN:
            case WINDOWS_CLOSE:
                return LeapApi.CMD_WINDOWS;
            default:
                return LeapApi.CMD_CLIMATE;
        }
    }

    /**
     * El cuerpo de la orden. El clima, en el modo elegido: frío o calefacción, manuales; automático, operate «auto» (el
     * coche decide) con el modo según el interior (interiorC; NaN sin dato: frío). El apagado depende del modelo (el T03
     * quiere el cuerpo entero).
     */
    /**
     * Models whose window command uses a 0-10 scale where only 0/2/5/10 move the glass. Seen on-car on the B10 and on
     * the C10 (kerniger, leapmotor-ha discussion #47, 22/06/2026: «5» opens about half, «50»/«100» ignored; and #142,
     * a C10 REEV fully opened by «10»). Only the T03 is known to read 0-100 %, so every other model gets the steps.
     */
    static boolean tenStepWindows(String carType) {
        return !CarCloudStore.isT03(carType);
    }

    /** The value for an opening of pct %: the nearest step that moves the glass (2/5/10), or the % on a T03. */
    static String windowValue(String carType, int pct) {
        if (!tenStepWindows(carType)) return Integer.toString(pct);
        return pct <= 30 ? "2" : pct <= 70 ? "5" : "10";
    }

    String content(String carType, double interiorC) {
        switch (kind) {
            case LOCK:
                return "{\"value\":\"lock\"}";
            case UNLOCK:
                return "{\"value\":\"unlock\"}";
            case TRUNK_OPEN:
            case FIND:
                return "{\"value\":\"true\"}";
            case TRUNK_CLOSE:
                return "{\"value\":\"false\"}";
            case CABLE_UNLOCK:
                return "{\"operation\":\"unlock\"}";
            case WINDOWS_OPEN:
                // «10» opened every window fully on B10 and C10 (#142): they read 0-10, only the T03 reads %.
                return "{\"value\":\"" + windowValue(carType, openPct) + "\"}";
            case WINDOWS_CLOSE:
                return "{\"value\":\"0\"}";
            case DEFROST:
                return climate("in", "hot", 32, 7, 1);
            case CLIMATE_OFF:
                return CarCloudStore.isT03(carType)
                        ? "{\"circle\":\"out\",\"mode\":\"wind\",\"operate\":\"off\",\"position\":\"all\",\"temperature\":\"26\",\"windlevel\":\"3\",\"wshld\":\"0\"}"
                        : "{\"operate\":\"off\"}";
            default:
                switch (mode) {
                    case COLD:
                        return climate("out", "cold", "manual", tempC, 4, 0);
                    case HEAT:
                        return climate("out", "hot", "manual", tempC, 4, 0);
                    default:
                        boolean hot = !Double.isNaN(interiorC) && interiorC < tempC;
                        return climate("out", hot ? "hot" : "cold", "auto", tempC, 3, 0);
                }
        }
    }

    private static String climate(String circle, String mode, int temp, int wind, int wshld) {
        return climate(circle, mode, "manual", temp, wind, wshld);
    }

    private static String climate(String circle, String mode, String operate, int temp, int wind, int wshld) {
        return String.format(Locale.ROOT, "{\"circle\":\"%s\",\"mode\":\"%s\",\"operate\":\"%s\",\"position\":\"all\","
                + "\"temperature\":\"%d\",\"windlevel\":\"%d\",\"wshld\":\"%d\"}", circle, mode, operate, temp, wind, wshld);
    }

    /** Lo que se hace, para la pantalla («Abrir el maletero», «Clima a 21 °C»). */
    String label() {
        switch (kind) {
            case LOCK:
                return com.headqlink.unit.companion.CompanionI18n.tr(
                        "Cerrar el coche", "Lock the car", "Fahrzeug verriegeln", "Chiudi l'auto", "Trancar o carro");
            case UNLOCK:
                return com.headqlink.unit.companion.CompanionI18n.tr(
                        "Abrir el coche", "Unlock the car", "Fahrzeug entriegeln", "Apri l'auto", "Destrancar o carro");
            case TRUNK_OPEN:
                return com.headqlink.unit.companion.CompanionI18n.tr(
                        "Abrir el maletero", "Open the trunk", "Kofferraum öffnen", "Apri il bagagliaio", "Abrir a bagageira");
            case TRUNK_CLOSE:
                return com.headqlink.unit.companion.CompanionI18n.tr(
                        "Cerrar el maletero", "Close the trunk", "Kofferraum schließen", "Chiudi il bagagliaio", "Fechar a bagageira");
            case CLIMATE_OFF:
                return com.headqlink.unit.companion.CompanionI18n.tr(
                        "Apagar el clima", "Turn off climate", "Klima ausschalten", "Spegni il clima", "Desligar climatização");
            case DEFROST:
                return com.headqlink.unit.companion.CompanionI18n.tr(
                        "Desempañar", "Defrost", "Entfrosten", "Sbrina", "Desembaciar");
            case FIND:
                return com.headqlink.unit.companion.CompanionI18n.tr(
                        "Localizar el coche", "Find the car", "Fahrzeug orten", "Trova l'auto", "Localizar o carro");
            case CABLE_UNLOCK:
                return com.headqlink.unit.companion.CompanionI18n.tr(
                        "Soltar el cable de carga", "Unlock charging cable", "Ladekabel entriegeln", "Sblocca il cavo di ricarica", "Soltar o cabo de carregamento");
            case WINDOWS_OPEN:
                if (openPct > 70) {
                    return com.headqlink.unit.companion.CompanionI18n.tr(
                            "Abrir ventanillas del todo", "Open windows fully", "Fenster ganz öffnen",
                            "Apri del tutto i finestrini", "Abrir os vidros por completo");
                }
                if (openPct > 30) {
                    return com.headqlink.unit.companion.CompanionI18n.tr(
                            "Abrir ventanillas a la mitad", "Open windows halfway", "Fenster halb öffnen",
                            "Apri i finestrini a metà", "Abrir os vidros a meio");
                }
                return com.headqlink.unit.companion.CompanionI18n.tr(
                        "Ventilar ventanillas", "Vent windows", "Fenster lüften", "Arieggia i finestrini", "Ventilar vidros");
            case WINDOWS_CLOSE:
                return com.headqlink.unit.companion.CompanionI18n.tr(
                        "Cerrar ventanillas", "Close windows", "Fenster schließen", "Chiudi i finestrini", "Fechar vidros");
            default:
                String prefix = mode == Mode.COLD
                        ? com.headqlink.unit.companion.CompanionI18n.tr("Frío a ", "Cooling to ", "Kühlen auf ", "Freddo a ", "Frio a ")
                        : mode == Mode.HEAT
                        ? com.headqlink.unit.companion.CompanionI18n.tr("Calefacción a ", "Heating to ", "Heizen auf ", "Riscaldamento a ", "Aquecimento a ")
                        : com.headqlink.unit.companion.CompanionI18n.tr("Clima a ", "Climate to ", "Klima auf ", "Clima a ", "Climatização a ");
                return prefix + tempC + " °C";
        }
    }

    /** Para el log (sin traducir). */
    @Override
    public String toString() {
        return kind == Kind.CLIMATE_ON ? "CLIMATE_ON " + mode + " " + tempC + " °C" : kind.name();
    }

    /** Los botones del widget (extra de CarControlActivity), o null. */
    static CarCommand fromButton(String name) {
        if (name == null) return null;
        switch (name) {
            case "lock":
                return new CarCommand(Kind.LOCK);
            case "unlock":
                return new CarCommand(Kind.UNLOCK);
            case "trunk":
                return new CarCommand(Kind.TRUNK_OPEN);
            case "climate":
                return new CarCommand(Kind.CLIMATE_ON);
            case "find":
                return new CarCommand(Kind.FIND);
            case "cable":
                return new CarCommand(Kind.CABLE_UNLOCK);
            default:
                return null;
        }
    }

    private static final Pattern NUMBER = Pattern.compile("\\b(\\d{2})\\b");

    /** Puro: como parse(spoken, defTemp, defMode), con 22 °C y automático si no se dicen. */
    static CarCommand parse(String spoken) {
        return parse(spoken, TEMP_DEFAULT, Mode.AUTO);
    }

    /** «clima automático», «Klima auf Automatik», «clima in auto»… pero no «apri l'auto» ni «öffne das Auto». */
    private static final Pattern AUTO_MODE = Pattern.compile(
            " automati| (clima|clim|aire|aria|klima|climate|air|ac|ar) (en |in |a |auf |em |no |on |to )?auto ");

    /**
     * Puro: la orden de una frase dicha («cierra el coche», «abre el maletero», «pon el clima a 21», «frío a 20»,
     * «calefacción», «clima automático», «desempaña», «apaga el aire», «dónde está el coche»), o null si no se entiende.
     * Sin temperatura o sin modo dichos, los de la última vez (defTemp, defMode).
     * En castellano, inglés, italiano, alemán, portugués y francés. «Auto» a secas es el coche (it, de, pt), no el clima
     * automático: «apri l'auto» encendía el clima (#151).
     */
    static CarCommand parse(String spoken, int defTemp, Mode defMode) {
        if (spoken == null) return null;
        String t = Normalizer.normalize(spoken.toLowerCase(Locale.ROOT).replace("ß", "ss"), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        t = " " + t.replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim() + " ";
        boolean close = has(t, " cierra", " cerrar", " cierre", " bloquea", " close", " lock ",
                " chiudi", " chiudere", " blocca",
                " schliess", " abschliess", " zuschliess", " verriegel", " sperr", " zusperr", " absperr",
                " fecha o", " fecha a", " fechar", " feche", " tranca", " bloqueia",
                " verrouill", " ferme", " bloque ");
        boolean open = has(t, " abre", " abrir", " desbloquea", " unlock", " open",
                " apri", " aprire", " sblocca",
                " offne", " oeffne", " offnen", " oeffnen", " aufschliess", " entriegel", " entsperr", " aufsperr",
                " destranca", " desbloqueia",
                " deverrouill", " ouvr", " debloque");
        // #151: la voz de Google oye a menudo «chiedi l'auto» por «chiudi l'auto».
        if (!close && has(t, " chiedi") && has(t, " auto ", " macchina", " vettura", " portiere", " porte ")) close = true;
        // Verbos separables del alemán: «schließ das Auto auf» abre, «mach den Kofferraum zu» cierra.
        if (has(t, " auf ") && has(t, " schliess", " sperr", " mach", " riegel")) {
            close = false;
            open = true;
        } else if (has(t, " zu ") && has(t, " mach", " schliess", " sperr")) {
            close = true;
        }
        boolean off = has(t, " apaga", " apagar", " quita", " para el", " parar", " desconecta", " off ", " stop ",
                " spegni", " spegnere", " ferma ", " disattiva",
                " aus ", " ausschalt", " abschalt", " ausmach", " stopp",
                " desliga", " desligar", " para o",
                " coupe", " eteins", " eteindre", " arrete", " desactive");
        if (has(t, " cable", " conector", " manguera", " charging plug", " charge plug",
                " cavo", " connettore", " spina", " kabel", " ladekabel", " stecker", " ladestecker", " cabo ", " ficha",
                " prise", " connecteur")
                && has(t, " desbloque", " suelta", " soltar", " libera", " quita", " unlock", " release",
                " sblocca", " rilascia", " stacca", " entriegel", " freigeb", " entsperr", " losen", " solta", " liberta",
                " deverrouill", " debloque", " libere", " detache")) {
            return new CarCommand(Kind.CABLE_UNLOCK);
        }
        // #168: las ventanillas, del todo, a la mitad o un poco («ventila»).
        if (has(t, " ventanill", " ventana", " cristal", " window", " finestrin", " finestr", " fenster", " vidro",
                " vidros", " janela", " vitre", " fenetre")) {
            boolean up = has(t, " sube", " subir", " roll up", " raise", " alza", " solleva", " hoch", " sobe", " subir",
                    " remonte");
            boolean down = has(t, " baja", " bajar", " roll down", " lower", " abbassa", " runter", " baixa", " baixar",
                    " baisse", " descend");
            if (close || (up && !down)) return new CarCommand(Kind.WINDOWS_CLOSE);
            if (down) open = true;
            boolean vent = has(t, " ventila", " un poco", " poquito", " a bit", " a little", " crack", " vent ",
                    " un po", " arieggia", " spiraglio", " etwas", " bisschen", " spalt", " luften", " lueften",
                    " um pouco", " pouco", " areja",
                    " entrouv", " un peu", " legerement", " aere");
            boolean half = has(t, " mitad", " medio", " half", " meta", " mezz", " halb", " meio", " metade", " moitie");
            if (open || vent || half) return new CarCommand(Kind.WINDOWS_OPEN, TEMP_DEFAULT, Mode.AUTO, vent ? 20 : half ? 50 : 100);
        }
        if (has(t, " maleter", " porton", " trunk", " boot ", " tailgate",
                " bagagliaio", " baule", " portellone", " kofferraum", " heckklappe", " porta malas", " bagageira",
                " coffre", " hayon")) {
            return new CarCommand(close ? Kind.TRUNK_CLOSE : Kind.TRUNK_OPEN);
        }
        if (has(t, " desempan", " desempen", " luna", " parabrisas", " defrost", " windshield",
                " sbrina", " parabrezza", " disappann", " enteis", " entfrost", " windschutzscheibe", " frontscheibe",
                " desembac", " para brisas",
                " degivr", " desembu", " pare brise")) {
            return off ? new CarCommand(Kind.CLIMATE_OFF) : new CarCommand(Kind.DEFROST);
        }
        boolean warm = has(t, " calienta", " calentar", " calefac", " calor", " warm", " heat",
                " riscalda", " scalda", " caldo", " heiz", " waerm", " aquec", " quente",
                " chauff", " chaud");
        boolean cool = has(t, " enfria", " enfriar", " refresca", " frio", " fresco", " cool", " cold",
                " raffredda", " rinfresca", " freddo", " kuhl", " kuehl", " kalt", " arrefec", " esfria",
                " refroidi", " froid", " rafraich");
        boolean auto = AUTO_MODE.matcher(t).find();
        if (warm || cool || auto || has(t, " clima", " aire", " temperatura", " grados", " climate", " air ", " ac ",
                " aria ", " gradi", " klima", " luftung", " lueftung", " grad ", " temperatur", " ar ", " graus",
                " clim", " degres")) {
            if (off || close) return new CarCommand(Kind.CLIMATE_OFF);
            Matcher m = NUMBER.matcher(t);
            Mode mode = warm ? Mode.HEAT : cool ? Mode.COLD : auto ? Mode.AUTO : defMode;
            return new CarCommand(Kind.CLIMATE_ON, m.find() ? Integer.parseInt(m.group(1)) : defTemp, mode);
        }
        if (has(t, " localiza", " donde esta", " encuentra", " busca", " pita", " pite", " pitar", " claxon", " bocina", " find", " where ",
                " trova", " dove ", " dov e ", " suona", " clacson", " finde", " wo ist", " wo steht", " hupe",
                " onde esta", " encontra", " procura", " buzina",
                " localise", " ou est", " ou se trouve", " klaxon")) {
            return new CarCommand(Kind.FIND);
        }
        if (close) return new CarCommand(Kind.LOCK);
        if (open) return new CarCommand(Kind.UNLOCK);
        return null;
    }

    private static boolean has(String t, String... words) {
        for (String w : words) if (t.contains(w)) return true;
        return false;
    }
}
