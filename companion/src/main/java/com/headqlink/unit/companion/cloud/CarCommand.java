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
                        "Cerrar el coche", "Lock the car", "Fahrzeug verriegeln", "Trancar o carro");
            case UNLOCK:
                return com.headqlink.unit.companion.CompanionI18n.tr(
                        "Abrir el coche", "Unlock the car", "Fahrzeug entriegeln", "Destrancar o carro");
            case TRUNK_OPEN:
                return com.headqlink.unit.companion.CompanionI18n.tr(
                        "Abrir el maletero", "Open the trunk", "Kofferraum öffnen", "Abrir a bagageira");
            case TRUNK_CLOSE:
                return com.headqlink.unit.companion.CompanionI18n.tr(
                        "Cerrar el maletero", "Close the trunk", "Kofferraum schließen", "Fechar a bagageira");
            case CLIMATE_OFF:
                return com.headqlink.unit.companion.CompanionI18n.tr(
                        "Apagar el clima", "Turn off climate", "Klima ausschalten", "Desligar climatização");
            case DEFROST:
                return com.headqlink.unit.companion.CompanionI18n.tr(
                        "Desempañar", "Defrost", "Entfrosten", "Desembaciar");
            case FIND:
                return com.headqlink.unit.companion.CompanionI18n.tr(
                        "Localizar el coche", "Find the car", "Fahrzeug orten", "Localizar o carro");
            case CABLE_UNLOCK:
                return com.headqlink.unit.companion.CompanionI18n.tr(
                        "Soltar el cable de carga", "Unlock charging cable", "Ladekabel entriegeln", "Soltar o cabo de carregamento");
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
                        "Cerrar ventanillas", "Close windows", "Fenster schließen", "Fechar vidros");
            default:
                String prefix = mode == Mode.COLD
                        ? com.headqlink.unit.companion.CompanionI18n.tr("Frío a ", "Cooling to ", "Kühlen auf ", "Frio a ")
                        : mode == Mode.HEAT
                        ? com.headqlink.unit.companion.CompanionI18n.tr("Calefacción a ", "Heating to ", "Heizen auf ", "Aquecimento a ")
                        : com.headqlink.unit.companion.CompanionI18n.tr("Clima a ", "Climate to ", "Klima auf ", "Climatização a ");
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

    /**
     * Puro: la orden de una frase dicha («cierra el coche», «abre el maletero», «pon el clima a 21», «frío a 20»,
     * «calefacción», «clima automático», «desempaña», «apaga el aire», «dónde está el coche»), o null si no se entiende.
     * Sin temperatura o sin modo dichos, los de la última vez (defTemp, defMode). En castellano y lo básico en inglés.
     */
    static CarCommand parse(String spoken, int defTemp, Mode defMode) {
        if (spoken == null) return null;
        String t = Normalizer.normalize(spoken.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        t = " " + t.replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim() + " ";
        boolean close = has(t, " cierra", " cerrar", " cierre", " bloquea", " close", " lock ");
        boolean off = has(t, " apaga", " apagar", " quita", " para el", " parar", " desconecta", " off ", " stop ");
        if (has(t, " cable", " conector", " manguera", " charging plug", " charge plug")
                && has(t, " desbloque", " suelta", " soltar", " libera", " quita", " unlock", " release")) {
            return new CarCommand(Kind.CABLE_UNLOCK);
        }
        if (has(t, " maleter", " porton", " trunk", " boot ", " tailgate")) {
            return new CarCommand(close ? Kind.TRUNK_CLOSE : Kind.TRUNK_OPEN);
        }
        if (has(t, " desempan", " desempen", " luna", " parabrisas", " defrost", " windshield")) {
            return off ? new CarCommand(Kind.CLIMATE_OFF) : new CarCommand(Kind.DEFROST);
        }
        boolean warm = has(t, " calienta", " calentar", " calefac", " calor", " warm", " heat");
        boolean cool = has(t, " enfria", " enfriar", " refresca", " frio", " fresco", " cool", " cold");
        boolean auto = has(t, " automatic", " auto ");
        if (warm || cool || auto || has(t, " clima", " aire", " temperatura", " grados", " climate", " air ", " ac ")) {
            if (off || close) return new CarCommand(Kind.CLIMATE_OFF);
            Matcher m = NUMBER.matcher(t);
            Mode mode = warm ? Mode.HEAT : cool ? Mode.COLD : auto ? Mode.AUTO : defMode;
            return new CarCommand(Kind.CLIMATE_ON, m.find() ? Integer.parseInt(m.group(1)) : defTemp, mode);
        }
        if (has(t, " localiza", " donde esta", " encuentra", " busca", " pita", " pite", " pitar", " claxon", " bocina", " find", " where ")) {
            return new CarCommand(Kind.FIND);
        }
        if (close) return new CarCommand(Kind.LOCK);
        if (has(t, " abre", " abrir", " desbloquea", " unlock", " open")) return new CarCommand(Kind.UNLOCK);
        return null;
    }

    private static boolean has(String t, String... words) {
        for (String w : words) if (t.contains(w)) return true;
        return false;
    }
}
