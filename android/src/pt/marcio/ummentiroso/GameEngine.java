package pt.marcio.ummentiroso;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Motor de regras do Um! Mentiroso (variante de bluff "Trust No One").
 *
 * Baralho de 112 cartas: por cor, números 0-9 normais + 0-9 mentirosos;
 * 2× Saltar/Inverter/+2 por cor (todos mentirosos); 2× Muda de Cor +4
 * (mentirosos); 6× Desafio Mentiroso (única ação virada para cima).
 *
 * Cartas normais jogam-se viradas para cima combinando cor/número/símbolo.
 * Cartas mentirosas jogam-se sempre viradas para baixo anunciando uma
 * identidade plausível — verdade se combinar, bluff se não combinar.
 * Qualquer jogador pode desafiar antes do turno seguinte: verdade =>
 * quem desafiou compra 1; mentira => quem jogou recolhe a carta e compra 1
 * e o efeito anunciado não acontece. Sem desafio, vale o anunciado,
 * incluindo efeitos de ação. 7 troca de mão, 0 passa as mãos.
 *
 * Código puro Java: testável na JVM. Bots só usam a própria mão e
 * informação pública (tamanhos de mão, anúncios, compras recentes).
 */
public final class GameEngine {
    private GameEngine() { }

    public static final int DIFF_EASY = 0, DIFF_NORMAL = 1, DIFF_HARD = 2;

    public static final Card.Color[] COLORS = {
            Card.Color.RED, Card.Color.YELLOW, Card.Color.GREEN, Card.Color.BLUE};

    // ---------------------------------------------------------------- anúncio

    /** Identidade anunciada para uma carta virada para baixo (ou topo atual). */
    public static final class Claim {
        public final Card.Color color; // WILD apenas para +4 / Desafio
        public final Card.Kind kind;
        public final int value;        // 0-9 para NUMBER, senão -1

        public Claim(Card.Color color, Card.Kind kind, int value) {
            this.color = color; this.kind = kind; this.value = value;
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

        public boolean isSeven() { return kind == Card.Kind.NUMBER && value == 7; }
        public boolean isZero() { return kind == Card.Kind.NUMBER && value == 0; }

        @Override public boolean equals(Object o) {
            if (!(o instanceof Claim)) return false;
            Claim c = (Claim) o;
            return color == c.color && kind == c.kind && value == c.value;
        }

        @Override public int hashCode() {
            return color.ordinal() * 100 + kind.ordinal() * 10 + (value + 1);
        }

        @Override public String toString() { return name(); }
    }

    public static Claim claimOf(Card card) {
        return new Claim(card.color, card.kind, card.value);
    }

    /** Verdade = a carta é exatamente o que foi anunciado. */
    public static boolean isTruth(Card card, Claim claim) {
        return claimOf(card).equals(claim);
    }

    // ---------------------------------------------------------------- baralho

    /** Baralho de 112 cartas da variante. */
    public static List<Card> buildDeck() {
        List<Card> deck = new ArrayList<Card>(112);
        for (Card.Color c : COLORS) {
            for (int v = 0; v <= 9; v++) {
                deck.add(new Card(c, Card.Kind.NUMBER, v, false)); // normal
                deck.add(new Card(c, Card.Kind.NUMBER, v, true));  // mentirosa
            }
            for (int i = 0; i < 2; i++) {
                deck.add(new Card(c, Card.Kind.SKIP, -1, true));
                deck.add(new Card(c, Card.Kind.REVERSE, -1, true));
                deck.add(new Card(c, Card.Kind.DRAW_TWO, -1, true));
            }
        }
        for (int i = 0; i < 2; i++) {
            deck.add(new Card(Card.Color.WILD, Card.Kind.WILD_DRAW_FOUR, -1, true));
        }
        for (int i = 0; i < 6; i++) {
            deck.add(new Card(Card.Color.WILD, Card.Kind.WILD_CHALLENGE, -1, false));
        }
        return deck;
    }

    public static void shuffle(List<Card> cards, Random random) {
        Collections.shuffle(cards, random);
    }

    /** Monte esgotado: baralha os descartes exceto a carta do topo. */
    public static int reshuffleDiscards(List<Card> drawPile, List<Card> discardPile, Random random) {
        if (discardPile.size() <= 1) return 0;
        Card top = discardPile.remove(discardPile.size() - 1);
        List<Card> recycled = new ArrayList<Card>(discardPile);
        discardPile.clear();
        discardPile.add(top);
        Collections.shuffle(recycled, random);
        drawPile.addAll(recycled);
        return recycled.size();
    }

    // ---------------------------------------------------------------- regras base

    /** Uma identidade combina com o topo (cor atual, número ou símbolo)? */
    public static boolean claimPlayable(Claim claim, Claim top, Card.Color currentColor) {
        if (claim.kind == Card.Kind.WILD_DRAW_FOUR
                || claim.kind == Card.Kind.WILD_CHALLENGE) return true;
        if (claim.color == currentColor) return true;
        if (top == null) return true;
        if (claim.kind == Card.Kind.NUMBER && top.kind == Card.Kind.NUMBER) {
            return claim.value == top.value;
        }
        return claim.kind == top.kind && claim.kind != Card.Kind.NUMBER;
    }

    /** Carta normal/Desafio pode ser jogada virada para cima agora? */
    public static boolean isPlayableFaceUp(Card card, Claim top, Card.Color currentColor) {
        if (card.liar) return false;
        return claimPlayable(claimOf(card), top, currentColor);
    }

    /**
     * A carta pode ser jogada de alguma forma agora? Normais e Desafio têm de
     * combinar; mentirosas podem sempre ir viradas para baixo (verdade ou bluff).
     */
    public static boolean canPlay(Card card, Claim top, Card.Color currentColor) {
        if (card.liar) return true;
        return isPlayableFaceUp(card, top, currentColor);
    }

    public static List<Card> playableCards(List<Card> hand, Claim top, Card.Color currentColor) {
        List<Card> out = new ArrayList<Card>();
        for (Card c : hand) if (canPlay(c, top, currentColor)) out.add(c);
        return out;
    }

    /** Há alguma jogada honesta (normal que combina, mentirosa verdadeira, Desafio)? */
    public static boolean hasHonestPlay(List<Card> hand, Claim top, Card.Color currentColor) {
        for (Card c : hand) {
            if (claimPlayable(claimOf(c), top, currentColor)) return true;
        }
        return false;
    }

    /** Anúncios plausíveis sobre o topo atual (para bluff ou verdade). */
    public static List<Claim> plausibleClaims(Claim top, Card.Color currentColor) {
        List<Claim> out = new ArrayList<Claim>();
        for (int v = 0; v <= 9; v++) out.add(new Claim(currentColor, Card.Kind.NUMBER, v));
        if (top != null && top.kind == Card.Kind.NUMBER) {
            for (Card.Color c : COLORS) {
                if (c != currentColor) out.add(new Claim(c, Card.Kind.NUMBER, top.value));
            }
        }
        out.add(new Claim(currentColor, Card.Kind.SKIP, -1));
        out.add(new Claim(currentColor, Card.Kind.REVERSE, -1));
        out.add(new Claim(currentColor, Card.Kind.DRAW_TWO, -1));
        if (top != null && top.kind != Card.Kind.NUMBER
                && top.kind != Card.Kind.WILD_DRAW_FOUR
                && top.kind != Card.Kind.WILD_CHALLENGE) {
            for (Card.Color c : COLORS) {
                if (c != currentColor) out.add(new Claim(c, top.kind, -1));
            }
        }
        out.add(new Claim(Card.Color.WILD, Card.Kind.WILD_DRAW_FOUR, -1));
        return out;
    }

    public static boolean hasColor(List<Card> hand, Card.Color color) {
        for (Card c : hand) if (c.color == color) return true;
        return false;
    }

    public static int handPoints(List<Card> hand) {
        int total = 0;
        for (Card c : hand) total += c.points();
        return total;
    }

    public static int nextIndex(int current, int direction, int steps, int players) {
        int idx = (current + direction * steps) % players;
        if (idx < 0) idx += players;
        return idx;
    }

    /** Resultado de um anúncio aceite: quem joga a seguir e penalidades. */
    public static final class Effect {
        public int nextPlayer;
        public int newDirection;
        public int victim = -1;
        public int victimDraw = 0;
        public boolean victimSkips = false;
    }

    public static Effect effectOf(Claim claim, int current, int direction, int players) {
        Effect e = new Effect();
        e.newDirection = direction;
        switch (claim.kind) {
            case SKIP:
                e.nextPlayer = nextIndex(current, direction, 2, players);
                break;
            case REVERSE:
                if (players == 2) {
                    e.nextPlayer = current; // a dois, Inverter = Saltar
                } else {
                    e.newDirection = -direction;
                    e.nextPlayer = nextIndex(current, e.newDirection, 1, players);
                }
                break;
            case DRAW_TWO:
            case WILD_DRAW_FOUR:
                e.victim = nextIndex(current, direction, 1, players);
                e.victimDraw = claim.kind == Card.Kind.DRAW_TWO ? 2 : 4;
                e.victimSkips = true;
                e.nextPlayer = nextIndex(current, direction, 2, players);
                break;
            default:
                e.nextPlayer = nextIndex(current, direction, 1, players);
                break;
        }
        return e;
    }

    public static Card.Color dominantColor(List<Card> hand) {
        Card.Color best = Card.Color.RED;
        int bestCount = -1;
        for (Card.Color c : COLORS) {
            int n = 0;
            for (Card card : hand) if (card.color == c) n++;
            if (n > bestCount) { bestCount = n; best = c; }
        }
        return best;
    }

    public static void sortHand(List<Card> hand) {
        Collections.sort(hand, new Comparator<Card>() {
            @Override public int compare(Card a, Card b) {
                int ca = colorOrder(a.color), cb = colorOrder(b.color);
                if (ca != cb) return ca - cb;
                int ka = kindOrder(a.kind), kb = kindOrder(b.kind);
                if (ka != kb) return ka - kb;
                if (a.value != b.value) return a.value - b.value;
                return (a.liar ? 1 : 0) - (b.liar ? 1 : 0);
            }
        });
    }

    private static int colorOrder(Card.Color c) {
        switch (c) {
            case RED: return 0;
            case YELLOW: return 1;
            case GREEN: return 2;
            case BLUE: return 3;
            default: return 4;
        }
    }

    private static int kindOrder(Card.Kind k) {
        switch (k) {
            case NUMBER: return 0;
            case SKIP: return 1;
            case REVERSE: return 2;
            case DRAW_TWO: return 3;
            case WILD_DRAW_FOUR: return 4;
            default: return 5;
        }
    }

    // ---------------------------------------------------------------- jogadas / IA

    /** Jogada completa: carta + anúncio (+ cor escolhida se aplicável). */
    public static final class Move {
        public Card card;                 // null => comprar
        public Claim claim;               // anúncio (verdade nas viradas para cima)
        public Card.Color chosenColor;    // para +4 / Desafio, senão null
        public boolean bluff;
        public String reason;
    }

    private static double scoreHonest(Card card, List<Card> hand, int nextHandSize,
                                      int difficulty) {
        double score = card.points();
        int sameColor = 0;
        for (Card c : hand) if (c.color == card.color && c.id != card.id) sameColor++;
        if (!card.isWild()) score += sameColor * 4;
        boolean nextDanger = nextHandSize <= 2;
        switch (card.kind) {
            case SKIP:
            case REVERSE:
                score += nextDanger ? 45 : 14;
                break;
            case DRAW_TWO:
                score += nextDanger ? 60 : 26;
                break;
            case WILD_DRAW_FOUR:
                score -= difficulty == DIFF_HARD ? 40 : 26;
                if (nextDanger) score += 55;
                if (hand.size() <= 2) score += 35;
                break;
            case WILD_CHALLENGE:
                // Poderoso com muitos adversários de mão cheia; guardar algum.
                score -= difficulty == DIFF_HARD ? 30 : 18;
                if (hand.size() <= 2) score += 40;
                break;
            default:
                if (card.value == 7) score += nextHandSize <= 3 ? 30 : 6;
                if (card.value == 0) score += 4;
                break;
        }
        if (hand.size() == 1) score += 1000;
        return score;
    }

    /** Melhor anúncio de bluff para uma carta mentirosa que não combina. */
    private static Claim bluffClaim(List<Card> hand, Claim top, Card.Color currentColor,
                                    int nextHandSize, int difficulty, Random random) {
        boolean nextDanger = nextHandSize <= 2;
        double r = random != null ? random.nextDouble() : 0.5;
        // Ações anunciadas travam o seguinte, mas atraem desafios.
        if (nextDanger && r < 0.55) return new Claim(currentColor, Card.Kind.DRAW_TWO, -1);
        if (nextDanger && r < 0.75) return new Claim(currentColor, Card.Kind.SKIP, -1);
        if (difficulty == DIFF_HARD && r < 0.12) {
            return new Claim(Card.Color.WILD, Card.Kind.WILD_DRAW_FOUR, -1);
        }
        if (r < 0.22) return new Claim(currentColor, Card.Kind.DRAW_TWO, -1);
        if (r < 0.34) return new Claim(currentColor, Card.Kind.SKIP, -1);
        if (r < 0.42) return new Claim(currentColor, Card.Kind.REVERSE, -1);
        // Número discreto da cor em jogo (evita 7/0 para não trocar de mão à toa).
        int[] quiet = {9, 8, 6, 5, 4, 3, 2, 1};
        int v = quiet[random != null ? random.nextInt(quiet.length) : 0];
        return new Claim(currentColor, Card.Kind.NUMBER, v);
    }

    /**
     * Escolha do bot. Só vê a própria mão e informação pública.
     * Devolve Move com card=null se decidir comprar.
     */
    public static Move botChooseMove(List<Card> hand, Claim top, Card.Color currentColor,
                                     int nextHandSize, int difficulty, Random random) {
        Move best = null;
        double bestScore = -1e9;
        boolean honestExists = hasHonestPlay(hand, top, currentColor);
        for (Card c : hand) {
            boolean honest = claimPlayable(claimOf(c), top, currentColor);
            if (!c.liar && !honest) continue; // normal que não combina não se joga
            Move m = new Move();
            m.card = c;
            double score;
            if (honest) {
                m.claim = claimOf(c);
                m.bluff = false;
                score = scoreHonest(c, hand, nextHandSize, difficulty);
                // Mentirosa verdadeira: bónus por poder atrair desafio falhado.
                if (c.liar) score += 6;
            } else {
                // Bluff com mentirosa que não combina.
                m.claim = bluffClaim(hand, top, currentColor, nextHandSize, difficulty, random);
                m.bluff = true;
                score = c.points() * 0.7;
                if (!honestExists) score += 55;             // alternativa é comprar
                else score -= difficulty == DIFF_EASY ? 6 : 34; // bluff desnecessário
                if (hand.size() == 1) score += 1000;        // tentar ganhar já
                if (hand.size() <= 2) score += 18;
                // Anunciar ação rende efeito se ninguém desafiar.
                if (m.claim.kind == Card.Kind.DRAW_TWO) score += nextHandSize <= 2 ? 34 : 12;
                if (m.claim.kind == Card.Kind.SKIP) score += nextHandSize <= 2 ? 26 : 8;
                if (m.claim.kind == Card.Kind.WILD_DRAW_FOUR) score += 16;
            }
            if (c.isWild()) {
                List<Card> rest = new ArrayList<Card>(hand);
                rest.remove(c);
                m.chosenColor = botChooseColor(rest, difficulty, random);
            }
            score += random.nextDouble() * (difficulty == DIFF_HARD ? 4 : 12);
            if (score > bestScore) { bestScore = score; best = m; }
        }
        if (best == null) {
            Move draw = new Move();
            draw.reason = "sem jogada";
            return draw;
        }
        // Distração do bot fácil: compra mesmo podendo jogar (nunca com 1 carta).
        if (difficulty == DIFF_EASY && hand.size() > 1 && random.nextDouble() < 0.10) {
            Move draw = new Move();
            draw.reason = "distração";
            return draw;
        }
        return best;
    }

    public static Card.Color botChooseColor(List<Card> handAfterPlay, int difficulty, Random random) {
        if (difficulty == DIFF_EASY && random.nextDouble() < 0.4) {
            return COLORS[random.nextInt(COLORS.length)];
        }
        return dominantColor(handAfterPlay);
    }

    /**
     * Suspeita pública (0..1) de um anúncio ser mentira, só com informação
     * visível: tipo de anúncio, tamanho da mão de quem jogou e se essa pessoa
     * comprou/passou recentemente (sinal de que não tinha a cor).
     */
    public static double publicSuspicion(Claim claim, int playerHandSizeAfter,
                                         boolean recentlyDrew) {
        double s = 0.18;
        if (claim.kind == Card.Kind.WILD_DRAW_FOUR) s += 0.34;
        else if (claim.kind == Card.Kind.DRAW_TWO) s += 0.20;
        else if (claim.kind == Card.Kind.SKIP || claim.kind == Card.Kind.REVERSE) s += 0.14;
        if (claim.isSeven()) s += 0.10;
        if (playerHandSizeAfter == 0) s += 0.22;      // última carta: vale desafiar
        else if (playerHandSizeAfter == 1) s += 0.10;
        if (recentlyDrew) s += 0.26;
        return Math.min(0.95, s);
    }

    /** O bot desafia este anúncio? (probabilidade por dificuldade e suspeita) */
    public static boolean botShouldChallenge(int difficulty, double suspicion, Random random) {
        double base = difficulty == DIFF_EASY ? 0.10 : difficulty == DIFF_NORMAL ? 0.28 : 0.45;
        double p = Math.min(0.92, base + suspicion * 0.55);
        return random.nextDouble() < p;
    }

    // ------------------------------------------------- Desafio Mentiroso (wild)

    /**
     * Carta que um jogador põe virada para baixo no Desafio Mentiroso:
     * prefere uma verdadeira da cor pedida (sem gastar Desafio/+4, que não
     * contam); sem cor, mente com a carta de menos pontos.
     */
    public static Card botPickFaceDown(List<Card> hand, Card.Color color,
                                       int difficulty, Random random) {
        Card bestTruth = null;
        for (Card c : hand) {
            if (c.color == color && !c.isWild()) {
                if (bestTruth == null || c.points() > bestTruth.points()) bestTruth = c;
            }
        }
        if (bestTruth != null) return bestTruth;
        Card bestLie = null;
        for (Card c : hand) {
            if (c.isWild()) continue; // wilds não contam para o Desafio
            if (bestLie == null || c.points() < bestLie.points()) bestLie = c;
        }
        if (bestLie != null) return bestLie;
        return hand.isEmpty() ? null : hand.get(0); // só wilds: põe um na mesma
    }

    /** Anúncio para a carta posta no Desafio: verdade se for da cor, senão mente na cor. */
    public static Claim faceDownClaim(Card card, Card.Color color) {
        if (card.color == color && !card.isWild()) return claimOf(card);
        if (card.kind == Card.Kind.NUMBER) return new Claim(color, Card.Kind.NUMBER, card.value);
        if (card.kind == Card.Kind.SKIP || card.kind == Card.Kind.REVERSE
                || card.kind == Card.Kind.DRAW_TWO) {
            return new Claim(color, card.kind, -1);
        }
        return new Claim(color, Card.Kind.NUMBER, 5);
    }

    public static boolean faceDownIsTruth(Card card, Card.Color color) {
        return card.color == color && !card.isWild();
    }

    public static boolean botCatchesUno(int difficulty, Random random) {
        double p = difficulty == DIFF_EASY ? 0.25 : difficulty == DIFF_NORMAL ? 0.60 : 0.90;
        return random.nextDouble() < p;
    }

    public static boolean botForgetsUno(int difficulty, Random random) {
        double p = difficulty == DIFF_EASY ? 0.35 : difficulty == DIFF_NORMAL ? 0.15 : 0.05;
        return random.nextDouble() < p;
    }

    // ---------------------------------------------------------------- sugestão

    /** Sugestão para o humano, incluindo bluff calculado quando compensa. */
    public static Move suggest(List<Card> hand, Claim top, Card.Color currentColor,
                               int nextHandSize) {
        Move best = null;
        double bestScore = -1e9;
        boolean honestExists = hasHonestPlay(hand, top, currentColor);
        for (Card c : hand) {
            boolean honest = claimPlayable(claimOf(c), top, currentColor);
            if (!c.liar && !honest) continue;
            Move m = new Move();
            m.card = c;
            double score;
            if (honest) {
                m.claim = claimOf(c);
                m.bluff = false;
                score = scoreHonest(c, hand, nextHandSize, DIFF_NORMAL) + (c.liar ? 6 : 0);
            } else {
                m.claim = bluffClaim(hand, top, currentColor, nextHandSize, DIFF_NORMAL, null);
                m.bluff = true;
                score = c.points() * 0.7 + (honestExists ? -30 : 55);
                if (hand.size() == 1) score += 1000;
                if (m.claim.kind == Card.Kind.DRAW_TWO) score += nextHandSize <= 2 ? 34 : 12;
            }
            if (c.isWild()) {
                List<Card> rest = new ArrayList<Card>(hand);
                rest.remove(c);
                m.chosenColor = dominantColor(rest);
            }
            if (score > bestScore) { bestScore = score; best = m; }
        }
        if (best == null) {
            Move draw = new Move();
            draw.reason = "Não tens carta jogável nem mentirosa para bluff: compra uma carta.";
            return draw;
        }
        best.reason = explain(best, hand, currentColor, nextHandSize, honestExists);
        return best;
    }

    private static String explain(Move m, List<Card> hand, Card.Color currentColor,
                                  int nextHandSize, boolean honestExists) {
        Card card = m.card;
        if (hand.size() == 1) {
            return m.bluff
                    ? "É a tua última carta: faz bluff anunciando «" + m.claim.name()
                            + "». Se ninguém desafiar, ganhas já!"
                    : "É a tua última carta — joga e vence a ronda!";
        }
        if (m.bluff) {
            return "Sem jogada honesta boa: faz bluff com a mentirosa " + card.name()
                    + " anunciando «" + m.claim.name() + "». Se te desafiarem, recolhes "
                    + "a carta e compras 1; se ninguém desafiar, vale o anúncio.";
        }
        switch (card.kind) {
            case DRAW_TWO:
                return nextHandSize <= 2
                        ? "O próximo tem poucas cartas: anuncia +2 virado para baixo e trava-o."
                        : "O +2 faz o próximo comprar 2 e perder a vez, e livra-te de 20 pontos.";
            case SKIP:
                return nextHandSize <= 2
                        ? "Salta a vez de quem está quase a ganhar."
                        : "Saltar tira a vez ao próximo e livra-te de 20 pontos.";
            case REVERSE:
                return "Inverter muda o sentido e pode afastar o perigo de quem tem poucas cartas.";
            case WILD_DRAW_FOUR:
                return "É verdade e o próximo compra 4. Escolhe " + m.chosenColor.label
                        + ", a tua cor mais forte.";
            case WILD_CHALLENGE:
                return "Desafio Mentiroso: escolhe " + m.chosenColor.label
                        + " e obriga todos a pôr uma carta virada para baixo. "
                        + "Desafia quem cheirar a mentira!";
            default:
                if (card.value == 7) {
                    return "O 7 obriga a trocar de mão: troca com quem tiver menos cartas.";
                }
                if (card.value == 0) {
                    return "O 0 faz todos passarem a mão no sentido do jogo.";
                }
                if (card.liar) {
                    return "Mentirosa verdadeira (" + card.name() + "): anuncia a verdade. "
                            + "Se te desafiarem, quem desafiou compra 1.";
                }
                if (card.points() >= 8) {
                    return "Livra-te de uma carta de muitos pontos (" + card.points()
                            + ") enquanto podes jogá-la.";
                }
                return "Mantém a cor " + card.color.label + ", onde tens mais cartas para seguir.";
        }
    }
}
