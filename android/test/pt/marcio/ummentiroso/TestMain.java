package pt.marcio.ummentiroso;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Testes JVM do motor do Um! Mentiroso. Falha o build se algo partir. */
public final class TestMain {
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError("FALHOU: " + msg);
    }

    public static void main(String[] args) {
        testDeck();
        testClaims();
        testEffects();
        testBotMoves();
        testWildChallengePick();
        testSuggestion();
        testSimulations();
        System.out.println("Testes Um! Mentiroso: " + checks + " verificações OK");
    }

    private static void testDeck() {
        List<Card> deck = GameEngine.buildDeck();
        check(deck.size() == 112, "baralho tem 112 cartas, tem " + deck.size());
        int regularNumbers = 0, liarNumbers = 0, skip = 0, reverse = 0, drawTwo = 0;
        int wd4 = 0, wc = 0;
        for (Card c : deck) {
            switch (c.kind) {
                case NUMBER: if (c.liar) liarNumbers++; else regularNumbers++; break;
                case SKIP: skip++; check(c.liar, "Saltar é mentirosa"); break;
                case REVERSE: reverse++; check(c.liar, "Inverter é mentirosa"); break;
                case DRAW_TWO: drawTwo++; check(c.liar, "+2 é mentirosa"); break;
                case WILD_DRAW_FOUR: wd4++; check(c.liar, "+4 é mentirosa"); break;
                case WILD_CHALLENGE: wc++; check(!c.liar, "Desafio joga-se virado para cima"); break;
            }
        }
        check(regularNumbers == 40, "40 números normais");
        check(liarNumbers == 40, "40 números mentirosos");
        check(skip == 8 && reverse == 8 && drawTwo == 8, "8 de cada ação colorida");
        check(wd4 == 2, "2 Muda de Cor +4");
        check(wc == 6, "6 Desafio Mentiroso");
        for (Card.Color color : GameEngine.COLORS) {
            for (int v = 0; v <= 9; v++) {
                int reg = 0, liar = 0;
                for (Card c : deck) {
                    if (c.color == color && c.kind == Card.Kind.NUMBER && c.value == v) {
                        if (c.liar) liar++; else reg++;
                    }
                }
                check(reg == 1 && liar == 1, "par normal/mentirosa " + color + " " + v);
            }
        }
        // Pontos
        check(new Card(Card.Color.RED, Card.Kind.NUMBER, 9, false).points() == 9, "número = valor");
        check(new Card(Card.Color.RED, Card.Kind.SKIP, -1, true).points() == 20, "ação = 20");
        check(new Card(Card.Color.WILD, Card.Kind.WILD_CHALLENGE, -1, false).points() == 50,
                "Desafio = 50");
    }

    private static void testClaims() {
        GameEngine.Claim top = new GameEngine.Claim(Card.Color.RED, Card.Kind.NUMBER, 3);
        // Anúncios plausíveis sobre 3 Vermelho
        check(GameEngine.claimPlayable(
                new GameEngine.Claim(Card.Color.RED, Card.Kind.NUMBER, 7), top, Card.Color.RED),
                "mesma cor é plausível");
        check(GameEngine.claimPlayable(
                new GameEngine.Claim(Card.Color.BLUE, Card.Kind.NUMBER, 3), top, Card.Color.RED),
                "mesmo número é plausível");
        check(!GameEngine.claimPlayable(
                new GameEngine.Claim(Card.Color.BLUE, Card.Kind.NUMBER, 5), top, Card.Color.RED),
                "outra cor e número não é plausível");
        check(GameEngine.claimPlayable(
                new GameEngine.Claim(Card.Color.WILD, Card.Kind.WILD_DRAW_FOUR, -1),
                top, Card.Color.RED), "+4 sempre plausível");
        for (GameEngine.Claim c : GameEngine.plausibleClaims(top, Card.Color.RED)) {
            check(GameEngine.claimPlayable(c, top, Card.Color.RED),
                    "plausibleClaims só devolve plausíveis: " + c);
        }
        // Verdade vs mentira: identidade exata
        Card liarRed3 = new Card(Card.Color.RED, Card.Kind.NUMBER, 3, true);
        check(GameEngine.isTruth(liarRed3, top), "3 Vermelho anunciado 3 Vermelho = verdade");
        check(!GameEngine.isTruth(liarRed3,
                new GameEngine.Claim(Card.Color.BLUE, Card.Kind.NUMBER, 3)),
                "anunciar outra cor = mentira, mesmo combinando o número");
        check(!GameEngine.isTruth(liarRed3,
                new GameEngine.Claim(Card.Color.RED, Card.Kind.DRAW_TWO, -1)),
                "anunciar +2 com um 3 = mentira");
        // canPlay: normal tem de combinar; mentirosa pode sempre (bluff)
        check(!GameEngine.canPlay(new Card(Card.Color.BLUE, Card.Kind.NUMBER, 5, false),
                top, Card.Color.RED), "normal que não combina não joga");
        check(GameEngine.canPlay(new Card(Card.Color.BLUE, Card.Kind.NUMBER, 5, true),
                top, Card.Color.RED), "mentirosa que não combina pode bluffar");
        check(GameEngine.canPlay(new Card(Card.Color.WILD, Card.Kind.WILD_CHALLENGE, -1, false),
                top, Card.Color.RED), "Desafio joga sempre");
        check(!GameEngine.isPlayableFaceUp(liarRed3, top, Card.Color.RED),
                "mentirosa nunca vai virada para cima");
    }

    private static void testEffects() {
        GameEngine.Effect skip = GameEngine.effectOf(
                new GameEngine.Claim(Card.Color.RED, Card.Kind.SKIP, -1), 0, 1, 4);
        check(skip.nextPlayer == 2, "Saltar salta o seguinte");
        GameEngine.Effect rev2 = GameEngine.effectOf(
                new GameEngine.Claim(Card.Color.RED, Card.Kind.REVERSE, -1), 0, 1, 2);
        check(rev2.nextPlayer == 0, "Inverter a 2 = jogar outra vez");
        GameEngine.Effect rev4 = GameEngine.effectOf(
                new GameEngine.Claim(Card.Color.RED, Card.Kind.REVERSE, -1), 1, 1, 4);
        check(rev4.newDirection == -1 && rev4.nextPlayer == 0, "Inverter muda sentido");
        GameEngine.Effect d2 = GameEngine.effectOf(
                new GameEngine.Claim(Card.Color.RED, Card.Kind.DRAW_TWO, -1), 3, 1, 4);
        check(d2.victim == 0 && d2.victimDraw == 2 && d2.nextPlayer == 1, "+2 vítima e salto");
        GameEngine.Effect d4 = GameEngine.effectOf(
                new GameEngine.Claim(Card.Color.WILD, Card.Kind.WILD_DRAW_FOUR, -1), 0, -1, 3);
        check(d4.victim == 2 && d4.victimDraw == 4 && d4.nextPlayer == 1, "+4 no sentido inverso");
        check(new GameEngine.Claim(Card.Color.RED, Card.Kind.NUMBER, 7).isSeven(), "7 detetado");
        check(new GameEngine.Claim(Card.Color.RED, Card.Kind.NUMBER, 0).isZero(), "0 detetado");
    }

    private static void testBotMoves() {
        Random random = new Random(42);
        // Em milhares de mãos aleatórias, a jogada do bot é sempre legal:
        // normal/Desafio combina; mentirosa anuncia algo plausível ou a verdade.
        for (int trial = 0; trial < 4000; trial++) {
            List<Card> deck = GameEngine.buildDeck();
            GameEngine.shuffle(deck, random);
            List<Card> hand = new ArrayList<Card>(deck.subList(0, 1 + random.nextInt(10)));
            Card.Color current = GameEngine.COLORS[random.nextInt(4)];
            GameEngine.Claim top = new GameEngine.Claim(current, Card.Kind.NUMBER,
                    random.nextInt(10));
            int diff = random.nextInt(3);
            GameEngine.Move m = GameEngine.botChooseMove(hand, top, current,
                    1 + random.nextInt(8), diff, random);
            if (m.card == null) continue;
            check(hand.contains(m.card), "bot joga carta da própria mão");
            check(GameEngine.canPlay(m.card, top, current), "jogada do bot é possível");
            check(GameEngine.claimPlayable(m.claim, top, current),
                    "anúncio do bot é plausível: " + m.claim);
            if (!m.card.liar) {
                check(GameEngine.isTruth(m.card, m.claim),
                        "carta virada para cima anuncia a verdade");
            }
            check(m.bluff == !GameEngine.isTruth(m.card, m.claim),
                    "flag bluff coerente com a verdade");
            if (m.card.isWild() && m.card.kind == Card.Kind.WILD_CHALLENGE) {
                check(m.chosenColor != null && m.chosenColor != Card.Color.WILD,
                        "Desafio escolhe cor");
            }
        }
        // Sem jogada honesta mas com mentirosa: bot normal/difícil bluffa em vez de comprar.
        List<Card> hand = new ArrayList<Card>();
        hand.add(new Card(Card.Color.BLUE, Card.Kind.NUMBER, 5, true));
        hand.add(new Card(Card.Color.GREEN, Card.Kind.NUMBER, 2, false));
        GameEngine.Claim top = new GameEngine.Claim(Card.Color.RED, Card.Kind.NUMBER, 3);
        int bluffs = 0;
        for (int i = 0; i < 200; i++) {
            GameEngine.Move m = GameEngine.botChooseMove(hand, top, Card.Color.RED, 5,
                    GameEngine.DIFF_NORMAL, random);
            if (m.card != null && m.bluff) bluffs++;
        }
        check(bluffs > 150, "bot bluffa quando não tem jogada honesta (" + bluffs + "/200)");
        // Só normais que não combinam: compra.
        List<Card> stuck = new ArrayList<Card>();
        stuck.add(new Card(Card.Color.BLUE, Card.Kind.NUMBER, 5, false));
        GameEngine.Move m = GameEngine.botChooseMove(stuck, top, Card.Color.RED, 5,
                GameEngine.DIFF_HARD, random);
        check(m.card == null, "sem mentirosa nem combinação, bot compra");
        // Suspeita pública cresce com anúncio forte e compra recente.
        double quiet = GameEngine.publicSuspicion(
                new GameEngine.Claim(Card.Color.RED, Card.Kind.NUMBER, 9), 6, false);
        double loud = GameEngine.publicSuspicion(
                new GameEngine.Claim(Card.Color.WILD, Card.Kind.WILD_DRAW_FOUR, -1), 0, true);
        check(loud > quiet, "suspeita: +4 última carta > número discreto");
        check(loud <= 0.95 && quiet >= 0, "suspeita dentro de [0,0.95]");
    }

    private static void testWildChallengePick() {
        Random random = new Random(7);
        List<Card> hand = new ArrayList<Card>();
        hand.add(new Card(Card.Color.BLUE, Card.Kind.NUMBER, 9, false));
        hand.add(new Card(Card.Color.RED, Card.Kind.NUMBER, 4, true));
        hand.add(new Card(Card.Color.WILD, Card.Kind.WILD_CHALLENGE, -1, false));
        Card pick = GameEngine.botPickFaceDown(hand, Card.Color.RED,
                GameEngine.DIFF_NORMAL, random);
        check(pick.color == Card.Color.RED, "Desafio: põe carta verdadeira da cor");
        check(GameEngine.faceDownIsTruth(pick, Card.Color.RED), "verdade detetada");
        Card lie = GameEngine.botPickFaceDown(hand, Card.Color.GREEN,
                GameEngine.DIFF_NORMAL, random);
        check(!lie.isWild(), "Desafio: não gasta wild (não contam)");
        check(!GameEngine.faceDownIsTruth(lie, Card.Color.GREEN), "mentira detetada");
        GameEngine.Claim claim = GameEngine.faceDownClaim(lie, Card.Color.GREEN);
        check(claim.color == Card.Color.GREEN, "anúncio mente na cor pedida");
    }

    private static void testSuggestion() {
        GameEngine.Claim top = new GameEngine.Claim(Card.Color.RED, Card.Kind.NUMBER, 3);
        List<Card> hand = new ArrayList<Card>();
        hand.add(new Card(Card.Color.BLUE, Card.Kind.NUMBER, 5, true));
        hand.add(new Card(Card.Color.GREEN, Card.Kind.NUMBER, 2, false));
        GameEngine.Move m = GameEngine.suggest(hand, top, Card.Color.RED, 5);
        check(m.card != null && m.bluff, "sugestão propõe bluff sem jogada honesta");
        check(m.reason != null && m.reason.contains("bluff"), "sugestão explica o bluff");
        List<Card> stuck = new ArrayList<Card>();
        stuck.add(new Card(Card.Color.BLUE, Card.Kind.NUMBER, 5, false));
        GameEngine.Move draw = GameEngine.suggest(stuck, top, Card.Color.RED, 5);
        check(draw.card == null && draw.reason.contains("compra"), "sugestão manda comprar");
    }

    /**
     * Rondas completas bot-contra-bot só com primitivas do motor:
     * conservação de cartas, anúncios plausíveis e término da ronda.
     */
    private static void testSimulations() {
        Random random = new Random(20261213L);
        int rounds = 0, bluffs = 0, caught = 0, challenges = 0, wildChallenges = 0;
        for (int game = 0; game < 300; game++) {
            int players = 2 + random.nextInt(5); // 2-6
            int difficulty = random.nextInt(3);
            List<Card> draw = GameEngine.buildDeck();
            GameEngine.shuffle(draw, random);
            List<List<Card>> hands = new ArrayList<List<Card>>();
            for (int i = 0; i < players; i++) {
                List<Card> hand = new ArrayList<Card>();
                for (int k = 0; k < 7; k++) hand.add(draw.remove(draw.size() - 1));
                hands.add(hand);
            }
            List<Card> discard = new ArrayList<Card>();
            Card starter = draw.remove(draw.size() - 1);
            while (starter.isAction()) {
                draw.add(0, starter);
                starter = draw.remove(draw.size() - 1);
            }
            discard.add(starter);
            GameEngine.Claim top = GameEngine.claimOf(starter);
            Card.Color current = starter.color;
            int direction = 1;
            int turn = 0;
            boolean[] recentlyDrew = new boolean[players];
            int winner = -1;
            for (int step = 0; step < 4000 && winner < 0; step++) {
                List<Card> hand = hands.get(turn);
                int next = GameEngine.nextIndex(turn, direction, 1, players);
                GameEngine.Move move = GameEngine.botChooseMove(hand, top, current,
                        hands.get(next).size(), difficulty, random);
                if (move.card == null) {
                    if (draw.isEmpty()) GameEngine.reshuffleDiscards(draw, discard, random);
                    if (!draw.isEmpty()) hand.add(draw.remove(draw.size() - 1));
                    recentlyDrew[turn] = true;
                    turn = next;
                    continue;
                }
                Card card = move.card;
                hand.remove(card);
                discard.add(card);
                recentlyDrew[turn] = false;
                check(GameEngine.claimPlayable(move.claim, top, current),
                        "simulação: anúncio plausível");
                if (card.kind == Card.Kind.WILD_CHALLENGE) {
                    wildChallenges++;
                    current = move.chosenColor;
                    top = new GameEngine.Claim(current, Card.Kind.WILD_CHALLENGE, -1);
                    if (hand.isEmpty()) { winner = turn; break; }
                    // Todos põem carta virada para baixo; desafia-se por suspeita.
                    Card[] placed = new Card[players];
                    GameEngine.Claim[] claims = new GameEngine.Claim[players];
                    for (int i = 0; i < players; i++) {
                        if (i == turn) continue;
                        placed[i] = GameEngine.botPickFaceDown(hands.get(i), current,
                                difficulty, random);
                        if (placed[i] != null) {
                            hands.get(i).remove(placed[i]);
                            claims[i] = GameEngine.faceDownClaim(placed[i], current);
                        }
                    }
                    boolean truthFound = false;
                    for (int i = 0; i < players && !truthFound; i++) {
                        if (i == turn || placed[i] == null) continue;
                        double s = GameEngine.publicSuspicion(claims[i],
                                hands.get(i).size(), recentlyDrew[i]);
                        if (!GameEngine.botShouldChallenge(difficulty, s, random)) continue;
                        challenges++;
                        if (GameEngine.faceDownIsTruth(placed[i], current)) {
                            truthFound = true;
                        } else {
                            caught++;
                            hands.get(i).add(placed[i]);
                            placed[i] = null;
                            if (draw.isEmpty()) GameEngine.reshuffleDiscards(draw, discard, random);
                            if (!draw.isEmpty()) hands.get(i).add(draw.remove(draw.size() - 1));
                        }
                    }
                    for (int i = 0; i < players; i++) {
                        if (i == turn || placed[i] == null) continue;
                        discard.add(Math.max(0, discard.size() - 1), placed[i]);
                        if (hands.get(i).isEmpty() && winner < 0) winner = i;
                    }
                    if (winner >= 0) break;
                    turn = next;
                    continue;
                }
                if (card.liar) {
                    if (move.bluff) bluffs++;
                    // Janela de desafio: primeiro desafiante por ordem de turno.
                    int challenger = -1;
                    double suspicion = GameEngine.publicSuspicion(move.claim,
                            hand.size(), recentlyDrew[turn]);
                    for (int k = 1; k < players; k++) {
                        int idx = GameEngine.nextIndex(turn, direction, k, players);
                        if (GameEngine.botShouldChallenge(difficulty, suspicion, random)) {
                            challenger = idx;
                            break;
                        }
                    }
                    if (challenger >= 0) {
                        challenges++;
                        if (GameEngine.isTruth(card, move.claim)) {
                            if (draw.isEmpty()) GameEngine.reshuffleDiscards(draw, discard, random);
                            if (!draw.isEmpty()) {
                                hands.get(challenger).add(draw.remove(draw.size() - 1));
                            }
                        } else {
                            caught++;
                            discard.remove(card);
                            hand.add(card);
                            if (draw.isEmpty()) GameEngine.reshuffleDiscards(draw, discard, random);
                            if (!draw.isEmpty()) hand.add(draw.remove(draw.size() - 1));
                            turn = next;
                            continue; // anúncio anulado, topo mantém-se
                        }
                    }
                }
                top = move.claim;
                current = move.claim.kind == Card.Kind.WILD_DRAW_FOUR && move.chosenColor != null
                        ? move.chosenColor : move.claim.color;
                if (hand.isEmpty()) { winner = turn; break; }
                if (move.claim.isSeven()) {
                    int target = -1;
                    for (int i = 0; i < players; i++) {
                        if (i != turn && (target < 0
                                || hands.get(i).size() < hands.get(target).size())) target = i;
                    }
                    List<Card> tmp = new ArrayList<Card>(hands.get(turn));
                    hands.get(turn).clear();
                    hands.get(turn).addAll(hands.get(target));
                    hands.get(target).clear();
                    hands.get(target).addAll(tmp);
                    turn = next;
                    continue;
                }
                if (move.claim.isZero()) {
                    List<List<Card>> copy = new ArrayList<List<Card>>();
                    for (List<Card> h : hands) copy.add(new ArrayList<Card>(h));
                    for (int i = 0; i < players; i++) {
                        int from = GameEngine.nextIndex(i, -direction, 1, players);
                        hands.get(i).clear();
                        hands.get(i).addAll(copy.get(from));
                    }
                    turn = next;
                    continue;
                }
                GameEngine.Effect effect = GameEngine.effectOf(move.claim, turn, direction, players);
                direction = effect.newDirection;
                if (effect.victim >= 0) {
                    for (int k = 0; k < effect.victimDraw; k++) {
                        if (draw.isEmpty()) GameEngine.reshuffleDiscards(draw, discard, random);
                        if (!draw.isEmpty()) {
                            hands.get(effect.victim).add(draw.remove(draw.size() - 1));
                        }
                    }
                }
                turn = effect.nextPlayer;
            }
            check(winner >= 0, "simulação termina com vencedor (jogo " + game + ")");
            int total = draw.size() + discard.size();
            for (List<Card> h : hands) total += h.size();
            check(total == 112, "conservação de cartas: " + total);
            rounds++;
        }
        check(rounds == 300, "300 rondas simuladas");
        check(bluffs > 0 && caught > 0 && challenges > 0 && wildChallenges > 0,
                "simulação exercitou bluff/desafio/Desafio: bluffs=" + bluffs
                        + " apanhados=" + caught + " desafios=" + challenges
                        + " wild=" + wildChallenges);
        System.out.println("Simulações: " + rounds + " rondas, " + bluffs + " bluffs, "
                + caught + " mentiras apanhadas, " + wildChallenges + " Desafios Mentiroso");
    }
}
