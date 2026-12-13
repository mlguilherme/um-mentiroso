package pt.marcio.ummentiroso;

/** Carta do jogo Um! Mentiroso. Modelo puro, sem dependências Android. */
public final class Card {
    public enum Color {
        RED("Vermelho"), YELLOW("Amarelo"), GREEN("Verde"), BLUE("Azul"), WILD("Muda de Cor");
        public final String label;
        Color(String label) { this.label = label; }
    }

    public enum Kind {
        NUMBER, SKIP, REVERSE, DRAW_TWO, WILD_DRAW_FOUR, WILD_CHALLENGE
    }

    private static int nextId = 1;

    public final int id;
    public final Color color;
    public final Kind kind;
    /** 0-9 para NUMBER; -1 para as restantes. */
    public final int value;
    /**
     * Carta Mentirosa: joga-se sempre virada para baixo, anunciando o que
     * supostamente é (verdade ou bluff). As restantes jogam-se viradas para cima.
     */
    public final boolean liar;

    public Card(Color color, Kind kind, int value, boolean liar) {
        this.id = nextId++;
        this.color = color;
        this.kind = kind;
        this.value = value;
        this.liar = liar;
    }

    public boolean isWild() {
        return kind == Kind.WILD_DRAW_FOUR || kind == Kind.WILD_CHALLENGE;
    }

    public boolean isAction() {
        return kind != Kind.NUMBER;
    }

    public int points() {
        switch (kind) {
            case NUMBER: return value;
            case SKIP:
            case REVERSE:
            case DRAW_TWO: return 20;
            default: return 50;
        }
    }

    /** Símbolo curto e claro da carta. */
    public String symbol() {
        switch (kind) {
            case NUMBER: return String.valueOf(value);
            case SKIP: return "⊘";
            case REVERSE: return "⇄";
            case DRAW_TWO: return "+2";
            case WILD_DRAW_FOUR: return "+4";
            case WILD_CHALLENGE: return "◉";
            default: return "?";
        }
    }

    public String name() {
        switch (kind) {
            case NUMBER: return value + " " + color.label;
            case SKIP: return "Saltar " + color.label;
            case REVERSE: return "Inverter " + color.label;
            case DRAW_TWO: return "+2 " + color.label;
            case WILD_DRAW_FOUR: return "Muda de Cor +4";
            case WILD_CHALLENGE: return "Desafio Mentiroso";
            default: return "?";
        }
    }

    @Override public String toString() { return name() + (liar ? " (mentirosa)" : ""); }
}
