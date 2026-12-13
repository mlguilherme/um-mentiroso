package pt.marcio.ummentiroso;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Um! Mentiroso — variante de bluff: cartas mentirosas viradas para baixo,
 * anúncios verdadeiros ou falsos e desafios. Só vês as tuas cartas.
 */
public class MainActivity extends Activity {

    private static final int SCR_MENU = 0, SCR_RULES = 1, SCR_GAME = 2,
            SCR_ROUND_END = 3, SCR_GAME_END = 4;
    private static final int OV_NONE = 0, OV_COLOR = 1, OV_CHALLENGE = 2,
            OV_DRAW_CHOICE = 3, OV_PAUSE = 4, OV_CLAIM = 5, OV_SWAP = 6,
            OV_WC_PICK = 7, OV_WC_CHALLENGE = 8;

    private static final int NAVY = 0xFF0B1D3A;
    private static final int TEAL = 0xFF0E3B2E;
    private static final int GOLD = 0xFFFFC94D;
    private static final int CREAM = 0xFFFFF6E0;
    private static final int INK = 0xFF14213D;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private GameView view;
    private SharedPreferences prefs;
    private ToneGenerator tone;

    // definições
    private int opponents = 3;
    private int difficulty = GameEngine.DIFF_NORMAL;
    private boolean quickMode = false;
    private boolean soundOn = true;

    // estatísticas
    private int statMatches = 0, statWins = 0, statRoundsWon = 0, statLiarsCaught = 0;

    // estado da partida
    private int screen = SCR_MENU;
    private int overlay = OV_NONE;
    private final List<Player> players = new ArrayList<Player>();
    private final List<Card> drawPile = new ArrayList<Card>();
    private final List<Card> discardPile = new ArrayList<Card>();
    private Card.Color currentColor = Card.Color.RED;
    private int direction = 1;
    private int currentPlayer = 0;
    private int round = 1;
    private int dealer = 0;
    private String message = "";
    private int generation = 0;
    private boolean botScheduled = false;
    private boolean roundOver = false;

    // interações pendentes
    private Card pendingWildCard = null;      // Desafio Mentiroso à espera de cor
    private Card drawnCard = null;            // carta comprada à espera de decisão
    // topo da mesa: identidade anunciada (a carta real pode estar virada para baixo)
    private GameEngine.Claim topClaim = null;
    private GameEngine.Claim prevClaim = null;
    private Card.Color prevColor = Card.Color.RED;
    private boolean topFaceDown = false;
    private boolean prevFaceDown = false;
    // anúncio pendente do humano
    private Card pendingClaimCard = null;
    private GameEngine.Claim pendingClaim = null;
    private final List<GameEngine.Claim> claimOptions = new ArrayList<GameEngine.Claim>();
    // desafio a carta virada para baixo
    private int liarPlayer = -1;
    private Card liarCard = null;
    private GameEngine.Claim liarClaim = null;
    private Card.Color liarChosenColor = null;
    private boolean liarRecentlyDrew = false;
    private int pendingPenaltyPlayer = -1;
    private int pendingPenaltyCount = 0;
    // Desafio Mentiroso (wild)
    private int wcPlayer = -1;
    private Card.Color wcColor = null;
    private Card[] wcCards = null;
    private GameEngine.Claim[] wcClaims = null;
    private boolean[] wcResolved = null;
    private boolean wcTruthFound = false;
    private int suggestedCardId = -1;
    private boolean preCalledUno = false;
    private boolean humanUnoPending = false;
    private int unoCatchBot = -1;
    private Runnable pendingContinuation = null;
    private int roundWinner = -1;
    private int roundPoints = 0;
    private boolean matchCounted = false;

    // animação
    private Card animCard = null;
    private boolean animBack = false;
    private float animFromX, animFromY, animToX, animToY;
    private long animStart = 0;
    private static final long ANIM_MS = 380;

    private float handScroll = 0f;
    private float rulesScroll = 0f;

    private static final class Player {
        final String name;
        final boolean isBot;
        final int avatarColor;
        final List<Card> hand = new ArrayList<Card>();
        int totalScore = 0;
        boolean saidUno = false;
        boolean recentlyDrew = false; // informação pública: comprou/passou há pouco
        Player(String name, boolean isBot, int avatarColor) {
            this.name = name; this.isBot = isBot; this.avatarColor = avatarColor;
        }
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("um_mentiroso", MODE_PRIVATE);
        opponents = Math.max(1, Math.min(5, prefs.getInt("opponents", 3)));
        difficulty = prefs.getInt("difficulty", GameEngine.DIFF_NORMAL);
        quickMode = prefs.getBoolean("quickMode", false);
        soundOn = prefs.getBoolean("soundOn", true);
        statMatches = prefs.getInt("statMatches", 0);
        statWins = prefs.getInt("statWins", 0);
        statRoundsWon = prefs.getInt("statRoundsWon", 0);
        statLiarsCaught = prefs.getInt("statLiarsCaught", 0);
        try { tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 55); } catch (Exception ignored) { }
        view = new GameView();
        setContentView(view);
    }

    @Override protected void onResume() {
        super.onResume();
        view.startTicker();
        if (screen == SCR_GAME && !roundOver && overlay == OV_NONE
                && !players.isEmpty() && players.get(currentPlayer).isBot && !botScheduled
                && pendingContinuation == null) {
            scheduleTurn();
        }
    }

    @Override protected void onPause() {
        super.onPause();
        view.stopTicker();
        savePrefs();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (tone != null) tone.release();
        super.onDestroy();
    }

    private void savePrefs() {
        if (prefs == null) return;
        prefs.edit()
                .putInt("opponents", opponents)
                .putInt("difficulty", difficulty)
                .putBoolean("quickMode", quickMode)
                .putBoolean("soundOn", soundOn)
                .putInt("statMatches", statMatches)
                .putInt("statWins", statWins)
                .putInt("statRoundsWon", statRoundsWon)
                .putInt("statLiarsCaught", statLiarsCaught)
                .apply();
    }

    private void beep(int toneType, int ms) {
        if (!soundOn || tone == null) return;
        try { tone.startTone(toneType, ms); } catch (Exception ignored) { }
    }

    private void soundPlay() { beep(ToneGenerator.TONE_PROP_ACK, 90); }
    private void soundDraw() { beep(ToneGenerator.TONE_PROP_BEEP, 70); }
    private void soundAction() { beep(ToneGenerator.TONE_PROP_NACK, 130); }
    private void soundWin() { beep(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 260); }

    // ---------------------------------------------------------------- fluxo

    private void scheduleDelayed(final Runnable r, long ms) {
        final int gen = generation;
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (gen != generation) return;
                if (overlay == OV_PAUSE && screen == SCR_GAME) {
                    scheduleDelayed(r, 400);
                    return;
                }
                r.run();
            }
        }, ms);
    }

    private void startMatch() {
        generation++;
        players.clear();
        players.add(new Player("Tu", false, 0xFF1E6EC8));
        String[] names = {"Marta", "Tiago", "Inês", "Rui", "Lena"};
        int[] avatarColors = {0xFFD62839, 0xFF20A054, 0xFFF5B000, 0xFF7B4FA6, 0xFFE56B9F};
        for (int i = 0; i < opponents; i++) {
            players.add(new Player(names[i], true, avatarColors[i]));
        }
        round = 1;
        matchCounted = false;
        screen = SCR_GAME;
        startRound();
    }

    private void startRound() {
        generation++;
        overlay = OV_NONE;
        roundOver = false;
        botScheduled = false;
        pendingContinuation = null;
        pendingWildCard = null;
        pendingClaimCard = null;
        pendingClaim = null;
        liarPlayer = -1;
        liarCard = null;
        wcPlayer = -1;
        wcCards = null;
        pendingPenaltyPlayer = -1;
        topFaceDown = false;
        drawnCard = null;
        unoCatchBot = -1;
        humanUnoPending = false;
        preCalledUno = false;
        suggestedCardId = -1;
        direction = 1;
        handScroll = 0;
        dealer = (round - 1) % players.size();

        drawPile.clear();
        discardPile.clear();
        drawPile.addAll(GameEngine.buildDeck());
        GameEngine.shuffle(drawPile, random);
        for (Player p : players) {
            p.hand.clear();
            p.saidUno = false;
            for (int i = 0; i < 7; i++) p.hand.add(drawPile.remove(drawPile.size() - 1));
        }
        GameEngine.sortHand(players.get(0).hand);

        // Primeira carta: se for ação, ignora-se e vira-se outra (regra oficial).
        // Mentirosa numérica conta como carta normal, virada para cima.
        Card starter = drawPile.remove(drawPile.size() - 1);
        while (starter.isAction()) {
            drawPile.add(0, starter);
            starter = drawPile.remove(drawPile.size() - 1);
        }
        discardPile.add(starter);
        topClaim = GameEngine.claimOf(starter);
        currentColor = starter.color;
        topFaceDown = false;
        currentPlayer = GameEngine.nextIndex(dealer, direction, 1, players.size());
        message = "Ronda " + round + " — primeira carta: " + starter.name()
                + ". Não confies em ninguém… 🤥";
        for (Player pl : players) pl.recentlyDrew = false;
                screen = SCR_GAME;
        view.invalidate();
        if (overlay == OV_NONE) scheduleTurn();
    }

    private Card topCard() {
        return discardPile.isEmpty() ? null : discardPile.get(discardPile.size() - 1);
    }

    private void scheduleTurn() {
        if (roundOver || screen != SCR_GAME || overlay != OV_NONE) return;
        view.invalidate();
        if (players.get(currentPlayer).isBot) {
            if (botScheduled) return;
            botScheduled = true;
            long delay = 950 + random.nextInt(750);
            scheduleDelayed(new Runnable() {
                @Override public void run() {
                    botScheduled = false;
                    if (screen == SCR_GAME && !roundOver && overlay == OV_NONE
                            && players.get(currentPlayer).isBot) {
                        botTurn();
                    }
                }
            }, delay);
        } else {
            List<Card> playable = GameEngine.playableCards(players.get(0).hand, topClaim, currentColor);
            if (playable.isEmpty()) {
                message = "A tua vez — sem carta jogável nem mentirosa. Toca em Comprar.";
            } else if (!message.startsWith("Sugestão")) {
                message = "A tua vez. Joga uma carta destacada (mentirosas vão viradas "
                        + "para baixo: verdade ou bluff!) ou compra.";
            }
            view.invalidate();
        }
    }

    private List<Card> drawCards(int playerIdx, int n, boolean animate) {
        List<Card> drawn = new ArrayList<Card>();
        for (int i = 0; i < n; i++) {
            if (drawPile.isEmpty()) {
                GameEngine.reshuffleDiscards(drawPile, discardPile, random);
            }
            if (drawPile.isEmpty()) break;
            Card c = drawPile.remove(drawPile.size() - 1);
            players.get(playerIdx).hand.add(c);
            drawn.add(c);
        }
        if (playerIdx == 0) GameEngine.sortHand(players.get(0).hand);
        if (players.get(playerIdx).hand.size() != 1) players.get(playerIdx).saidUno = false;
        if (animate && !drawn.isEmpty()) {
            float[] from = pileAnchor(true);
            float[] to = playerAnchor(playerIdx);
            startAnim(null, true, from[0], from[1], to[0], to[1]);
            soundDraw();
        }
        return drawn;
    }

    private void humanPlay(Card card) {
        if (screen != SCR_GAME || overlay != OV_NONE || currentPlayer != 0 || roundOver) return;
        if (!GameEngine.canPlay(card, topClaim, currentColor)) {
            message = "Essa carta normal não combina. Precisas de " + currentColor.label
                    + ", do mesmo número/símbolo, ou de uma mentirosa para bluff.";
            soundAction();
            view.invalidate();
            return;
        }
        if (card.kind == Card.Kind.WILD_CHALLENGE) {
            pendingWildCard = card;
            overlay = OV_COLOR;
            view.invalidate();
            return;
        }
        if (card.liar) {
            pendingClaimCard = card;
            buildClaimOptions(card);
            overlay = OV_CLAIM;
            view.invalidate();
            return;
        }
        executePlay(0, card, GameEngine.claimOf(card), null);
    }

    /** Anúncios que o humano pode fazer com esta mentirosa. */
    private void buildClaimOptions(Card card) {
        claimOptions.clear();
        GameEngine.Claim truth = GameEngine.claimOf(card);
        if (GameEngine.claimPlayable(truth, topClaim, currentColor)) claimOptions.add(truth);
        GameEngine.Claim[] bluffs = {
                new GameEngine.Claim(currentColor, Card.Kind.DRAW_TWO, -1),
                new GameEngine.Claim(currentColor, Card.Kind.SKIP, -1),
                new GameEngine.Claim(currentColor, Card.Kind.REVERSE, -1),
                new GameEngine.Claim(currentColor, Card.Kind.NUMBER, 7),
                new GameEngine.Claim(currentColor, Card.Kind.NUMBER, 0),
                new GameEngine.Claim(currentColor, Card.Kind.NUMBER, 9),
                new GameEngine.Claim(Card.Color.WILD, Card.Kind.WILD_DRAW_FOUR, -1)};
        for (GameEngine.Claim c : bluffs) {
            if (!claimOptions.contains(c)) claimOptions.add(c);
        }
    }

    private void onClaimChosen(GameEngine.Claim claim) {
        overlay = OV_NONE;
        Card card = pendingClaimCard;
        pendingClaimCard = null;
        if (card == null) return;
        if (claim.kind == Card.Kind.WILD_DRAW_FOUR) {
            pendingClaimCard = card;
            pendingClaim = claim;
            overlay = OV_COLOR;
            view.invalidate();
            return;
        }
        executePlay(0, card, claim, null);
    }

    /**
     * Joga uma carta. Normais e Desafio vão virados para cima; mentirosas vão
     * viradas para baixo com o anúncio dado e abrem janela de desafio.
     */
    private void executePlay(final int playerIdx, final Card card,
                             final GameEngine.Claim claim, Card.Color chosenColor) {
        Player player = players.get(playerIdx);
        player.hand.remove(card);
        discardPile.add(card);
        suggestedCardId = -1;
        liarRecentlyDrew = player.recentlyDrew;
        player.recentlyDrew = false;

        float[] from = playerAnchor(playerIdx);
        float[] to = pileAnchor(false);
        startAnim(card, card.liar, from[0], from[1], to[0], to[1]);
        if (card.isAction()) soundAction(); else soundPlay();

        if (card.kind == Card.Kind.WILD_CHALLENGE) {
            prevClaim = topClaim; prevColor = currentColor; prevFaceDown = topFaceDown;
            topClaim = new GameEngine.Claim(chosenColor, Card.Kind.WILD_CHALLENGE, -1);
            currentColor = chosenColor;
            topFaceDown = false;
            message = (playerIdx == 0 ? "Jogaste" : player.name + " jogou")
                    + " Desafio Mentiroso e escolheu " + chosenColor.label + "! ◉";
            view.invalidate();
            if (player.hand.isEmpty()) {
                finishRound(playerIdx, claim);
                return;
            }
            scheduleDelayed(new Runnable() {
                @Override public void run() { startWildChallenge(playerIdx, chosenColor); }
            }, 900);
            return;
        }

        if (card.liar) {
            prevClaim = topClaim; prevColor = currentColor; prevFaceDown = topFaceDown;
            topClaim = claim;
            currentColor = claim.kind == Card.Kind.WILD_DRAW_FOUR && chosenColor != null
                    ? chosenColor : claim.color;
            topFaceDown = true;
            liarPlayer = playerIdx;
            liarCard = card;
            liarClaim = claim;
            liarChosenColor = chosenColor;
            message = (playerIdx == 0 ? "Jogaste virada para baixo e dizes: «"
                    : player.name + " joga virada para baixo e diz: «")
                    + claim.name() + "» 🤥";
            if (claim.kind == Card.Kind.WILD_DRAW_FOUR) {
                message += " Cor: " + currentColor.label + ".";
            }
            view.invalidate();
            scheduleDelayed(new Runnable() {
                @Override public void run() { challengeWindow(); }
            }, 1100);
            return;
        }

        // Carta normal, virada para cima.
        prevClaim = topClaim; prevColor = currentColor; prevFaceDown = topFaceDown;
        topClaim = claim;
        currentColor = card.color;
        topFaceDown = false;
        message = (playerIdx == 0 ? "Jogaste " : player.name + " jogou ") + card.name() + ".";
        view.invalidate();
        afterPlay(playerIdx, claim);
    }

    /** Janela de desafio depois de uma carta virada para baixo. */
    private void challengeWindow() {
        if (roundOver || liarPlayer < 0) return;
        if (liarPlayer == 0) {
            // Bots decidem por ordem de turno; o primeiro que desafiar, desafia.
            double suspicion = GameEngine.publicSuspicion(liarClaim,
                    players.get(0).hand.size(), liarRecentlyDrew);
            for (int step = 1; step < players.size(); step++) {
                int idx = GameEngine.nextIndex(0, direction, step, players.size());
                if (GameEngine.botShouldChallenge(difficulty, suspicion, random)) {
                    message = players.get(idx).name + " desafia-te: «Mostra lá isso!» ⚔";
                    view.invalidate();
                    final int challenger = idx;
                    scheduleDelayed(new Runnable() {
                        @Override public void run() { resolveLiarChallenge(challenger); }
                    }, 1200);
                    return;
                }
            }
            acceptLiarPlay("Ninguém te desafiou. O anúncio vale… desta vez. 😏");
        } else {
            overlay = OV_CHALLENGE;
            message = players.get(liarPlayer).name + " anunciou «" + liarClaim.name()
                    + "». Desafias ou aceitas?";
            view.invalidate();
        }
    }

    private void acceptLiarPlay(String msg) {
        overlay = OV_NONE;
        message = msg;
        int playerIdx = liarPlayer;
        GameEngine.Claim claim = liarClaim;
        liarPlayer = -1;
        liarCard = null;
        view.invalidate();
        scheduleDelayed(new Runnable() {
            @Override public void run() { afterPlay(playerIdx, claim); }
        }, 800);
    }

    /** Humano aceitou: os outros bots ainda podem desafiar. */
    private void humanAcceptsLiar() {
        overlay = OV_NONE;
        double suspicion = GameEngine.publicSuspicion(liarClaim,
                players.get(liarPlayer).hand.size(), liarRecentlyDrew);
        for (int step = 1; step < players.size(); step++) {
            int idx = GameEngine.nextIndex(liarPlayer, direction, step, players.size());
            if (idx == 0) continue;
            if (GameEngine.botShouldChallenge(difficulty, suspicion * 0.7, random)) {
                message = players.get(idx).name + " desafia " + players.get(liarPlayer).name
                        + ": «Mostra lá isso!» ⚔";
                view.invalidate();
                final int challenger = idx;
                scheduleDelayed(new Runnable() {
                    @Override public void run() { resolveLiarChallenge(challenger); }
                }, 1200);
                return;
            }
        }
        acceptLiarPlay("Ninguém desafiou. Vale o anúncio «" + liarClaim.name() + "».");
    }

    private void resolveLiarChallenge(int challenger) {
        overlay = OV_NONE;
        int playerIdx = liarPlayer;
        Card card = liarCard;
        GameEngine.Claim claim = liarClaim;
        liarPlayer = -1;
        liarCard = null;
        boolean truth = GameEngine.isTruth(card, claim);
        topFaceDown = false; // carta revelada na mesa
        soundAction();
        if (truth) {
            message = "Era verdade! Era mesmo " + card.name() + ". "
                    + (challenger == 0 ? "Compras 1 carta." : players.get(challenger).name + " compra 1 carta.");
            // Penalidade depois de eventual troca/passa de mãos (regra do 7/0).
            pendingPenaltyPlayer = challenger;
            pendingPenaltyCount = 1;
            view.invalidate();
            scheduleDelayed(new Runnable() {
                @Override public void run() { afterPlay(playerIdx, claim); }
            }, 1300);
        } else {
            discardPile.remove(card);
            players.get(playerIdx).hand.add(card);
            if (playerIdx == 0) GameEngine.sortHand(players.get(0).hand);
            drawCards(playerIdx, 1, true);
            topClaim = prevClaim;
            currentColor = prevColor;
            topFaceDown = prevFaceDown;
            if (challenger == 0) statLiarsCaught++;
            savePrefs();
            message = "MENTIRA apanhada! Era " + card.name() + ", não «" + claim.name() + "». "
                    + (playerIdx == 0 ? "Recolhes a carta e compras 1. 😅"
                            : players.get(playerIdx).name + " recolhe a carta e compra 1. 😄");
            currentPlayer = GameEngine.nextIndex(playerIdx, direction, 1, players.size());
            view.invalidate();
            scheduleDelayed(new Runnable() {
                @Override public void run() { scheduleTurn(); }
            }, 1500);
        }
    }

    /** Janela do “UM!” antes de o jogo avançar. */
    private void handleUnoMoment(final int playerIdx, final Runnable continuation) {
        Player player = players.get(playerIdx);
        if (playerIdx == 0) {
            if (preCalledUno) {
                player.saidUno = true;
                preCalledUno = false;
                message += " Disseste UM! a tempo. 🎉";
                scheduleDelayed(continuation, 650);
                return;
            }
            humanUnoPending = true;
            pendingContinuation = continuation;
            message += " Ficaste com 1 carta — toca em UM! depressa!";
            view.invalidate();
            scheduleDelayed(new Runnable() {
                @Override public void run() {
                    if (!humanUnoPending) return;
                    humanUnoPending = false;
                    pendingContinuation = null;
                    if (GameEngine.botCatchesUno(difficulty, random)) {
                        drawCards(0, 2, true);
                        message = "Esqueceste-te de dizer UM! e apanharam-te: compras 2 cartas. 😅";
                        soundAction();
                    } else {
                        message = "Ninguém reparou que não disseste UM!… desta vez escapaste.";
                    }
                    view.invalidate();
                    scheduleDelayed(continuation, 900);
                }
            }, 3500);
        } else {
            if (GameEngine.botForgetsUno(difficulty, random)) {
                player.saidUno = false;
                unoCatchBot = playerIdx;
                pendingContinuation = continuation;
                message += " " + player.name + " ficou com 1 carta…";
                view.invalidate();
                scheduleDelayed(new Runnable() {
                    @Override public void run() {
                        if (unoCatchBot != playerIdx) return;
                        unoCatchBot = -1;
                        pendingContinuation = null;
                        scheduleDelayed(continuation, 250);
                    }
                }, 4000);
            } else {
                player.saidUno = true;
                message += " " + player.name + " diz: UM! 🎉";
                scheduleDelayed(continuation, 800);
            }
        }
        view.invalidate();
    }

    /** Depois de a jogada valer: vitória, UM! e efeito do anúncio. */
    private void afterPlay(final int playerIdx, final GameEngine.Claim claim) {
        if (roundOver) return;
        Player player = players.get(playerIdx);
        if (player.hand.isEmpty()) {
            finishRound(playerIdx, claim);
            return;
        }
        final Runnable continuation = new Runnable() {
            @Override public void run() { applyEffect(playerIdx, claim); }
        };
        if (player.hand.size() == 1) {
            handleUnoMoment(playerIdx, continuation);
        } else {
            player.saidUno = false;
            scheduleDelayed(continuation, 500);
        }
    }

    private void applyEffect(int playerIdx, GameEngine.Claim claim) {
        if (roundOver) return;
        if (claim.isSeven()) {
            if (playerIdx == 0) {
                overlay = OV_SWAP;
                message = "7! Escolhe com quem trocas de mão.";
                view.invalidate();
                return;
            }
            int target = smallestHandOpponent(playerIdx);
            swapHands(playerIdx, target);
            message += " " + players.get(playerIdx).name + " troca de mão com "
                    + (target == 0 ? "ti" : players.get(target).name) + "! 🔀";
            finishEffect(playerIdx, GameEngine.nextIndex(playerIdx, direction, 1, players.size()));
            return;
        }
        if (claim.isZero()) {
            passHands();
            message += " 0! Todos passam a mão no sentido do jogo. 🔄";
            finishEffect(playerIdx, GameEngine.nextIndex(playerIdx, direction, 1, players.size()));
            return;
        }
        GameEngine.Effect effect = GameEngine.effectOf(claim, playerIdx, direction, players.size());
        direction = effect.newDirection;
        if (effect.victim >= 0 && effect.victimDraw > 0) {
            drawCards(effect.victim, effect.victimDraw, true);
            message += " " + (effect.victim == 0 ? "Compras" : players.get(effect.victim).name + " compra")
                    + " " + effect.victimDraw + " e perde a vez.";
        } else if (claim.kind == Card.Kind.SKIP) {
            int skipped = GameEngine.nextIndex(playerIdx, direction, 1, players.size());
            message += " " + (skipped == 0 ? "Perdes" : players.get(skipped).name + " perde") + " a vez.";
        } else if (claim.kind == Card.Kind.REVERSE) {
            message += players.size() == 2 ? " Joga outra vez quem inverteu." : " Sentido invertido.";
        }
        finishEffect(playerIdx, effect.nextPlayer);
    }

    private void finishEffect(int playerIdx, int nextPlayer) {
        if (pendingPenaltyPlayer >= 0) {
            drawCards(pendingPenaltyPlayer, pendingPenaltyCount, true);
            pendingPenaltyPlayer = -1;
            pendingPenaltyCount = 0;
        }
        currentPlayer = nextPlayer;
        view.invalidate();
        scheduleDelayed(new Runnable() {
            @Override public void run() { scheduleTurn(); }
        }, 700);
    }

    private int smallestHandOpponent(int playerIdx) {
        int best = -1;
        for (int i = 0; i < players.size(); i++) {
            if (i == playerIdx) continue;
            if (best < 0 || players.get(i).hand.size() < players.get(best).hand.size()) best = i;
        }
        return best;
    }

    private void swapHands(int a, int b) {
        List<Card> tmp = new ArrayList<Card>(players.get(a).hand);
        players.get(a).hand.clear();
        players.get(a).hand.addAll(players.get(b).hand);
        players.get(b).hand.clear();
        players.get(b).hand.addAll(tmp);
        GameEngine.sortHand(players.get(0).hand);
        for (Player p : players) if (p.hand.size() != 1) p.saidUno = false;
    }

    private void passHands() {
        List<List<Card>> hands = new ArrayList<List<Card>>();
        for (Player p : players) hands.add(new ArrayList<Card>(p.hand));
        for (int i = 0; i < players.size(); i++) {
            int from = GameEngine.nextIndex(i, -direction, 1, players.size());
            players.get(i).hand.clear();
            players.get(i).hand.addAll(hands.get(from));
            if (players.get(i).hand.size() != 1) players.get(i).saidUno = false;
        }
        GameEngine.sortHand(players.get(0).hand);
    }

    // ------------------------------------------------ Desafio Mentiroso (wild)

    private void startWildChallenge(int playerIdx, Card.Color color) {
        wcPlayer = playerIdx;
        wcColor = color;
        wcCards = new Card[players.size()];
        wcClaims = new GameEngine.Claim[players.size()];
        wcResolved = new boolean[players.size()];
        wcTruthFound = false;
        boolean humanMustPick = false;
        for (int i = 0; i < players.size(); i++) {
            if (i == playerIdx) continue;
            if (i == 0) {
                humanMustPick = true;
            } else {
                Card pick = GameEngine.botPickFaceDown(players.get(i).hand, color, difficulty, random);
                if (pick != null) {
                    players.get(i).hand.remove(pick);
                    wcCards[i] = pick;
                    wcClaims[i] = GameEngine.faceDownClaim(pick, color);
                } else {
                    wcResolved[i] = true;
                }
            }
        }
        if (humanMustPick) {
            overlay = OV_WC_PICK;
            message = players.get(playerIdx).name + " escolheu " + color.label
                    + ". Põe uma carta virada para baixo a dizer que é " + color.label + "…";
            view.invalidate();
        } else {
            announceWildChallenge();
        }
    }

    private void humanPicksFaceDown(Card card) {
        overlay = OV_NONE;
        players.get(0).hand.remove(card);
        wcCards[0] = card;
        wcClaims[0] = GameEngine.faceDownClaim(card, wcColor);
        announceWildChallenge();
    }

    private void announceWildChallenge() {
        StringBuilder sb = new StringBuilder();
        sb.append("Cartas viradas para baixo: ");
        boolean first = true;
        for (int i = 0; i < players.size(); i++) {
            if (i == wcPlayer || wcCards[i] == null) continue;
            if (!first) sb.append(" · ");
            first = false;
            sb.append(i == 0 ? "Tu" : players.get(i).name)
              .append(" diz «").append(wcClaims[i].name()).append("»");
        }
        message = sb.toString();
        view.invalidate();
        scheduleDelayed(new Runnable() {
            @Override public void run() { wildChallengeStep(); }
        }, 1400);
    }

    private void wildChallengeStep() {
        if (roundOver || wcPlayer < 0) return;
        if (wcTruthFound || allWildResolved()) {
            finishWildChallenge();
            return;
        }
        if (wcPlayer == 0) {
            overlay = OV_WC_CHALLENGE;
            message = "Quem desafias? Quem mentiu recolhe e compra 1; "
                    + "se apanhares uma verdade, os restantes safam-se.";
            view.invalidate();
            return;
        }
        // Bot desafia o anúncio mais suspeito, com probabilidade da dificuldade.
        int target = -1;
        double bestSuspicion = -1;
        for (int i = 0; i < players.size(); i++) {
            if (i == wcPlayer || wcCards[i] == null || wcResolved[i]) continue;
            double s = GameEngine.publicSuspicion(wcClaims[i],
                    players.get(i).hand.size(), players.get(i).recentlyDrew);
            if (s > bestSuspicion) { bestSuspicion = s; target = i; }
        }
        if (target >= 0 && GameEngine.botShouldChallenge(difficulty, bestSuspicion, random)) {
            message = players.get(wcPlayer).name + " desafia "
                    + (target == 0 ? "ti" : players.get(target).name) + "! ⚔";
            view.invalidate();
            final int t = target;
            scheduleDelayed(new Runnable() {
                @Override public void run() { resolveWildOne(t); }
            }, 1200);
        } else {
            message = players.get(wcPlayer).name + " não desafia mais ninguém.";
            view.invalidate();
            scheduleDelayed(new Runnable() {
                @Override public void run() { finishWildChallenge(); }
            }, 1000);
        }
    }

    private boolean allWildResolved() {
        for (int i = 0; i < players.size(); i++) {
            if (i != wcPlayer && wcCards[i] != null && !wcResolved[i]) return false;
        }
        return true;
    }

    private void resolveWildOne(int target) {
        overlay = OV_NONE;
        wcResolved[target] = true;
        Card card = wcCards[target];
        boolean truth = GameEngine.faceDownIsTruth(card, wcColor);
        soundAction();
        if (truth) {
            wcTruthFound = true;
            message = (target == 0 ? "Disseste" : players.get(target).name + " disse")
                    + " a verdade: era " + card.name() + "! Os restantes safam-se.";
        } else {
            players.get(target).hand.add(card);
            if (target == 0) GameEngine.sortHand(players.get(0).hand);
            drawCards(target, 1, true);
            wcCards[target] = null;
            if (wcPlayer == 0) statLiarsCaught++;
            savePrefs();
            message = "MENTIRA! " + (target == 0 ? "A tua carta era " : "A carta de "
                    + players.get(target).name + " era ") + card.name()
                    + ". Recolhe e compra 1. 😄";
        }
        view.invalidate();
        scheduleDelayed(new Runnable() {
            @Override public void run() { wildChallengeStep(); }
        }, 1500);
    }

    private void finishWildChallenge() {
        overlay = OV_NONE;
        int playerIdx = wcPlayer;
        List<Integer> winners = new ArrayList<Integer>();
        for (int i = 0; i < players.size(); i++) {
            if (i == playerIdx || wcCards[i] == null) continue;
            // Verdade ou não desafiado: a carta sai da mão, por baixo do Desafio.
            discardPile.add(Math.max(0, discardPile.size() - 1), wcCards[i]);
            if (players.get(i).hand.isEmpty()) winners.add(i);
            wcCards[i] = null;
        }
        wcPlayer = -1;
        wcCards = null;
        if (!winners.isEmpty()) {
            if (winners.size() > 1) {
                message = "Vários jogadores ficaram sem cartas no Desafio e vencem juntos!";
            }
            finishRound(winners.get(0),
                    new GameEngine.Claim(wcColor, Card.Kind.WILD_CHALLENGE, -1));
            return;
        }
        message = "Desafio terminado. Segue em " + wcColor.label + ".";
        currentPlayer = GameEngine.nextIndex(playerIdx, direction, 1, players.size());
        view.invalidate();
        scheduleDelayed(new Runnable() {
            @Override public void run() { scheduleTurn(); }
        }, 900);
    }

    private void humanDraw() {
        if (screen != SCR_GAME || overlay != OV_NONE || currentPlayer != 0 || roundOver) return;
        preCalledUno = false;
        List<Card> drawn = drawCards(0, 1, true);
        if (drawn.isEmpty()) {
            message = "Não há cartas para comprar. Passas a vez.";
            players.get(0).recentlyDrew = true;
            currentPlayer = GameEngine.nextIndex(0, direction, 1, players.size());
            scheduleDelayed(new Runnable() {
                @Override public void run() { scheduleTurn(); }
            }, 800);
            view.invalidate();
            return;
        }
        drawnCard = drawn.get(0);
        if (GameEngine.canPlay(drawnCard, topClaim, currentColor)) {
            overlay = OV_DRAW_CHOICE;
            message = drawnCard.liar
                    ? "Compraste " + drawnCard.name() + " (mentirosa): podes jogá-la já, "
                            + "verdade ou bluff."
                    : "Compraste " + drawnCard.name() + ", que podes jogar já.";
        } else {
            message = "Compraste " + drawnCard.name() + ", que não serve. Passas a vez.";
            players.get(0).recentlyDrew = true;
            drawnCard = null;
            currentPlayer = GameEngine.nextIndex(0, direction, 1, players.size());
            scheduleDelayed(new Runnable() {
                @Override public void run() { scheduleTurn(); }
            }, 1000);
        }
        view.invalidate();
    }

    private void botTurn() {
        if (roundOver || screen != SCR_GAME) return;
        final int idx = currentPlayer;
        Player bot = players.get(idx);
        int nextIdx = GameEngine.nextIndex(idx, direction, 1, players.size());
        GameEngine.Move move = GameEngine.botChooseMove(bot.hand, topClaim, currentColor,
                players.get(nextIdx).hand.size(), difficulty, random);
        if (move.card == null) {
            List<Card> drawn = drawCards(idx, 1, true);
            if (drawn.isEmpty()) {
                message = bot.name + " não tem carta nem monte para comprar: passa.";
                bot.recentlyDrew = true;
                currentPlayer = nextIdx;
                scheduleDelayed(new Runnable() {
                    @Override public void run() { scheduleTurn(); }
                }, 800);
                view.invalidate();
                return;
            }
            final Card d = drawn.get(0);
            double playProb = difficulty == GameEngine.DIFF_EASY ? 0.6 : 0.88;
            if (GameEngine.canPlay(d, topClaim, currentColor) && random.nextDouble() < playProb) {
                message = bot.name + " comprou e joga a carta comprada.";
                view.invalidate();
                scheduleDelayed(new Runnable() {
                    @Override public void run() {
                        if (currentPlayer == idx && !roundOver) {
                            List<Card> single = new ArrayList<Card>();
                            single.add(d);
                            int nxt = GameEngine.nextIndex(idx, direction, 1, players.size());
                            GameEngine.Move m = GameEngine.botChooseMove(single, topClaim,
                                    currentColor, players.get(nxt).hand.size(), difficulty, random);
                            if (m.card != null) executePlay(idx, m.card, m.claim, m.chosenColor);
                            else passBot(idx);
                        }
                    }
                }, 750);
            } else {
                passBot(idx);
            }
            return;
        }
        executePlay(idx, move.card, move.claim, move.chosenColor);
    }

    private void passBot(int idx) {
        players.get(idx).recentlyDrew = true;
        message = players.get(idx).name + " comprou uma carta e passa a vez.";
        currentPlayer = GameEngine.nextIndex(idx, direction, 1, players.size());
        view.invalidate();
        scheduleDelayed(new Runnable() {
            @Override public void run() { scheduleTurn(); }
        }, 850);
    }

    private void finishRound(final int winner, GameEngine.Claim lastClaim) {
        roundOver = true;
        // Penalidade final de +2/+4 anunciado conta para os pontos.
        if (lastClaim.kind == Card.Kind.DRAW_TWO || lastClaim.kind == Card.Kind.WILD_DRAW_FOUR) {
            int victim = GameEngine.nextIndex(winner, direction, 1, players.size());
            int n = lastClaim.kind == Card.Kind.DRAW_TWO ? 2 : 4;
            drawCards(victim, n, true);
        }
        if (pendingPenaltyPlayer >= 0) {
            drawCards(pendingPenaltyPlayer, pendingPenaltyCount, true);
            pendingPenaltyPlayer = -1;
            pendingPenaltyCount = 0;
        }
        int points = 0;
        for (int i = 0; i < players.size(); i++) {
            if (i != winner) points += GameEngine.handPoints(players.get(i).hand);
        }
        roundWinner = winner;
        roundPoints = points;
        players.get(winner).totalScore += points;
        if (winner == 0) statRoundsWon++;
        boolean matchEnds = quickMode || players.get(winner).totalScore >= 500;
        if (matchEnds && !matchCounted) {
            matchCounted = true;
            statMatches++;
            // Campeão é quem tem mais pontos no fim.
            int champion = 0;
            for (int i = 1; i < players.size(); i++) {
                if (players.get(i).totalScore > players.get(champion).totalScore) champion = i;
            }
            if (champion == 0) statWins++;
        }
        savePrefs();
        message = (winner == 0 ? "Venceste a ronda" : players.get(winner).name + " venceu a ronda")
                + " e soma " + points + " pontos!";
        if (winner == 0) soundWin(); else soundAction();
        view.invalidate();
        final boolean ends = matchEnds;
        scheduleDelayed(new Runnable() {
            @Override public void run() {
                screen = ends ? SCR_GAME_END : SCR_ROUND_END;
                view.invalidate();
            }
        }, 1400);
    }

    private void doSuggestion() {
        if (screen != SCR_GAME || currentPlayer != 0 || overlay != OV_NONE) return;
        int nextIdx = GameEngine.nextIndex(0, direction, 1, players.size());
        GameEngine.Move m = GameEngine.suggest(players.get(0).hand, topClaim, currentColor,
                players.get(nextIdx).hand.size());
        suggestedCardId = m.card != null ? m.card.id : -1;
        message = "Sugestão: " + m.reason;
        beep(ToneGenerator.TONE_PROP_BEEP, 80);
        view.invalidate();
    }

    private void startAnim(Card card, boolean back, float fx, float fy, float tx, float ty) {
        animCard = card;
        animBack = back;
        animFromX = fx; animFromY = fy; animToX = tx; animToY = ty;
        animStart = System.currentTimeMillis();
        view.invalidate();
    }

    // âncoras em coordenadas do ecrã (preenchidas pela View)
    private float viewW = 400, viewH = 800;
    private float[] pileAnchor(boolean drawPileAnchor) {
        float cx = viewW / 2f;
        float cy = viewH * 0.47f;
        float offset = Math.min(viewW * 0.19f, 86f * viewDensity());
        return new float[]{cx + (drawPileAnchor ? -offset : offset), cy};
    }

    private float viewDensity() {
        return getResources().getDisplayMetrics().density;
    }

    private float[] playerAnchor(int idx) {
        if (idx == 0) return new float[]{viewW / 2f, viewH * 0.88f};
        float[][] pos = opponentPositions();
        int oi = Math.min(idx - 1, pos.length - 1);
        return new float[]{pos[oi][0] * viewW, pos[oi][1] * viewH};
    }

    /** Posições relativas (x,y) dos adversários conforme a quantidade. */
    private float[][] opponentPositions() {
        int n = Math.max(1, players.size() - 1);
        if (n == 1) return new float[][]{{0.50f, 0.20f}};
        if (n == 2) return new float[][]{{0.24f, 0.20f}, {0.76f, 0.20f}};
        if (n == 3) return new float[][]{{0.17f, 0.21f}, {0.50f, 0.17f}, {0.83f, 0.21f}};
        if (n == 4) return new float[][]{{0.20f, 0.18f}, {0.80f, 0.18f},
                {0.20f, 0.315f}, {0.80f, 0.315f}};
        return new float[][]{{0.16f, 0.18f}, {0.50f, 0.15f}, {0.84f, 0.18f},
                {0.28f, 0.315f}, {0.72f, 0.315f}};
    }

    private int championIndex() {
        int best = 0;
        for (int i = 1; i < players.size(); i++) {
            if (players.get(i).totalScore > players.get(best).totalScore) best = i;
        }
        return best;
    }

    // ==================================================================== View

    private final class Btn {
        final String id, label;
        final RectF rect;
        final boolean enabled;
        final int style; // 0 normal, 1 primário dourado, 2 perigo, 3 selecionado
        Btn(String id, String label, RectF rect, boolean enabled, int style) {
            this.id = id; this.label = label; this.rect = rect;
            this.enabled = enabled; this.style = style;
        }
    }

    private final class GameView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final List<Btn> buttons = new ArrayList<Btn>();
        private final List<RectF> handRects = new ArrayList<RectF>();
        private float downX, downY, lastTouchX, lastTouchY;
        private boolean downInHand = false, dragged = false;
        private final Runnable ticker = new Runnable() {
            @Override public void run() {
                invalidate();
                handler.postDelayed(this, 60);
            }
        };

        GameView() { super(MainActivity.this); }

        void startTicker() {
            handler.removeCallbacks(ticker);
            handler.post(ticker);
        }

        void stopTicker() { handler.removeCallbacks(ticker); }

        private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
        private float sp(float v) { return v * getResources().getDisplayMetrics().scaledDensity; }

        // ------------------------------------------------------------ desenho geral

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            viewW = getWidth();
            viewH = getHeight();
            drawBackground(canvas);
            buttons.clear();
            switch (screen) {
                case SCR_MENU: drawMenu(canvas); break;
                case SCR_RULES: drawRules(canvas); break;
                case SCR_GAME: drawGame(canvas); break;
                case SCR_ROUND_END: drawRoundEnd(canvas, false); break;
                case SCR_GAME_END: drawRoundEnd(canvas, true); break;
            }
            if (screen == SCR_GAME && overlay != OV_NONE) drawOverlay(canvas);
            for (Btn b : buttons) drawButton(canvas, b);
        }

        private void drawBackground(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            LinearGradient grad = new LinearGradient(0, 0, 0, h,
                    new int[]{NAVY, 0xFF10294D, TEAL}, null, Shader.TileMode.CLAMP);
            paint.setShader(grad);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
            // estrelinhas douradas subtis, determinísticas
            paint.setColor(0x33FFD678);
            for (int i = 0; i < 42; i++) {
                float x = (i * 173.3f) % w;
                float y = (i * 311.7f) % h;
                canvas.drawCircle(x, y, dp(1.6f), paint);
            }
        }

        private void text(Canvas canvas, String s, float x, float y, float sizeSp, int color,
                          Paint.Align align, boolean bold) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            paint.setTextSize(sp(sizeSp));
            paint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            paint.setTextAlign(align);
            canvas.drawText(s, x, y, paint);
            paint.setTextAlign(Paint.Align.LEFT);
        }

        private int drawWrapped(Canvas canvas, String s, float x, float y, float maxW,
                                float sizeSp, int color, boolean bold, float lineH) {
            paint.setTextSize(sp(sizeSp));
            paint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            String[] words = s.split(" ");
            StringBuilder line = new StringBuilder();
            int lines = 0;
            for (String word : words) {
                String trial = line.length() == 0 ? word : line + " " + word;
                if (paint.measureText(trial) > maxW && line.length() > 0) {
                    text(canvas, line.toString(), x, y + lines * lineH, sizeSp, color,
                            Paint.Align.LEFT, bold);
                    lines++;
                    line = new StringBuilder(word);
                } else {
                    line = new StringBuilder(trial);
                }
            }
            if (line.length() > 0) {
                text(canvas, line.toString(), x, y + lines * lineH, sizeSp, color,
                        Paint.Align.LEFT, bold);
                lines++;
            }
            return lines;
        }

        private void pill(Canvas canvas, RectF r, int fill, int stroke) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(fill);
            canvas.drawRoundRect(r, r.height() / 2f, r.height() / 2f, paint);
            if (stroke != 0) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.6f));
                paint.setColor(stroke);
                canvas.drawRoundRect(r, r.height() / 2f, r.height() / 2f, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }

        private void addBtn(String id, String label, float x, float y, float w, float h,
                            boolean enabled, int style) {
            buttons.add(new Btn(id, label, new RectF(x, y, x + w, y + h), enabled, style));
        }

        private void drawButton(Canvas canvas, Btn b) {
            RectF r = b.rect;
            // sombra
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x55000000);
            canvas.drawRoundRect(new RectF(r.left, r.top + dp(3), r.right, r.bottom + dp(3)),
                    dp(16), dp(16), paint);
            int fill, txt;
            if (b.style >= 10) {
                Card.Color[] cols = {Card.Color.RED, Card.Color.YELLOW, Card.Color.GREEN, Card.Color.BLUE};
                fill = colorValue(cols[b.style - 10]);
                txt = cols[b.style - 10] == Card.Color.YELLOW ? INK : Color.WHITE;
            }
            else if (!b.enabled) { fill = 0xFF3A4763; txt = 0xFF9FB0CC; }
            else if (b.style == 1) { fill = GOLD; txt = INK; }
            else if (b.style == 2) { fill = 0xFFD62839; txt = Color.WHITE; }
            else if (b.style == 3) { fill = 0xFF1E6EC8; txt = Color.WHITE; }
            else { fill = 0xEEFFFFFF; txt = INK; }
            paint.setColor(fill);
            canvas.drawRoundRect(r, dp(16), dp(16), paint);
            if (b.style == 3 && b.enabled) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(2.4f));
                paint.setColor(GOLD);
                canvas.drawRoundRect(r, dp(16), dp(16), paint);
                paint.setStyle(Paint.Style.FILL);
            }
            float size = r.height() > dp(52) ? 19 : 15.5f;
            // encolher texto se não couber
            paint.setTextSize(sp(size));
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            while (paint.measureText(b.label) > r.width() - dp(14) && size > 11) {
                size -= 1;
                paint.setTextSize(sp(size));
            }
            text(canvas, b.label, r.centerX(), r.centerY() + sp(size) * 0.36f, size, txt,
                    Paint.Align.CENTER, true);
        }

        // ------------------------------------------------------------ menu

        private void drawMenu(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            // leque de cartas do logótipo
            Card[] logoCards = {
                    new Card(Card.Color.RED, Card.Kind.NUMBER, 7, true),
                    new Card(Card.Color.YELLOW, Card.Kind.SKIP, -1, true),
                    new Card(Card.Color.GREEN, Card.Kind.WILD_CHALLENGE, -1, false),
                    new Card(Card.Color.BLUE, Card.Kind.DRAW_TWO, -1, true)};
            float cw = Math.min(dp(92), w * 0.24f), ch = cw * 1.45f;
            float cy = h * 0.185f;
            float[] angles = {-21, -7, 7, 21};
            for (int i = 0; i < 4; i++) {
                float cx = w / 2f + (i - 1.5f) * cw * 0.62f;
                canvas.save();
                canvas.rotate(angles[i], cx, cy + ch * 0.55f);
                drawCard(canvas, logoCards[i], cx - cw / 2, cy - ch / 2, cw, ch, false, false);
                canvas.restore();
            }
            text(canvas, "UM! MENTIROSO", w / 2, h * 0.345f, 36, CREAM, Paint.Align.CENTER, true);
            text(canvas, "Não confies em ninguém… 🤥", w / 2, h * 0.378f, 15,
                    0xFFC9D6F2, Paint.Align.CENTER, false);

            float x = dp(22), bw = w - dp(44);
            float y = h * 0.405f;
            y = segmented(canvas, "Adversários", new String[]{"1", "2", "3", "4", "5"},
                    opponents - 1, x, y, bw, "opp");
            y = segmented(canvas, "Dificuldade", new String[]{"Fácil", "Normal", "Difícil"},
                    difficulty, x, y, bw, "diff");
            y = segmented(canvas, "Modo", new String[]{"Ronda rápida", "Até 500"},
                    quickMode ? 0 : 1, x, y, bw, "mode");
            y = segmented(canvas, "Som", new String[]{"Ligado", "Desligado"},
                    soundOn ? 0 : 1, x, y, bw, "sound");

            addBtn("play", "▶  JOGAR", x, y + dp(8), bw, dp(60), true, 1);
            addBtn("rules", "Como jogar", x, y + dp(78), bw, dp(50), true, 0);
            text(canvas, "Partidas: " + statMatches + "  ·  Vitórias: " + statWins
                            + "  ·  Rondas: " + statRoundsWon
                            + "  ·  Mentiras apanhadas: " + statLiarsCaught,
                    w / 2, y + dp(158), 13.5f, 0xFF9FB0CC, Paint.Align.CENTER, false);
        }

        private float segmented(Canvas canvas, String label, String[] options, int selected,
                                float x, float y, float totalW, String idPrefix) {
            text(canvas, label, x, y + dp(15), 14.5f, 0xFFC9D6F2, Paint.Align.LEFT, true);
            float bw = (totalW - dp(8) * (options.length - 1)) / options.length;
            for (int i = 0; i < options.length; i++) {
                addBtn(idPrefix + i, options[i], x + i * (bw + dp(8)), y + dp(22), bw, dp(42),
                        true, i == selected ? 3 : 0);
            }
            return y + dp(76);
        }

        // ------------------------------------------------------------ regras

        private void drawRules(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            text(canvas, "Como jogar", w / 2, dp(52), 28, CREAM, Paint.Align.CENTER, true);
            String[] lines = {
                    "🎯 Objetivo: ser o primeiro a ficar sem cartas.",
                    "🃏 7 cartas cada um. Só vês as tuas; os outros",
                    "     mostram só o verso e quantas têm.",
                    "🎨 Cartas NORMAIS jogam-se viradas para cima,",
                    "     combinando cor, número ou símbolo do topo.",
                    "🤥 Cartas MENTIROSAS (círculo branco no canto)",
                    "     jogam-se SEMPRE viradas para baixo, dizendo",
                    "     o que são. Se combinarem, podes dizer a",
                    "     verdade; se não, faz bluff com um anúncio",
                    "     plausível (cor em jogo, mesmo número/símbolo",
                    "     ou +4). Todas as ações são mentirosas!",
                    "⚔ DESAFIO: antes do turno seguinte, qualquer um",
                    "     pode desafiar. Verdade → quem desafiou compra",
                    "     1. Mentira → quem jogou recolhe a carta,",
                    "     compra 1 e o efeito anunciado não acontece.",
                    "     Sem desafio, vale o anúncio — mesmo mentira!",
                    "⊘ Saltar · ⇄ Inverter (a 2 = Saltar) · +2 compra",
                    "     2 e perde a vez. +4: próximo compra 4, perdes",
                    "     a vez dele e escolhes a cor. Sem empilhar.",
                    "7️⃣ Jogar/anunciar 7: trocas de mão com quem",
                    "     escolheres. 0️⃣ Anunciar 0: todos passam a mão",
                    "     no sentido do jogo.",
                    "◉ DESAFIO MENTIROSO (única ação virada para cima):",
                    "     escolhes uma cor e todos os outros põem uma",
                    "     carta virada para baixo a dizer que é dessa cor",
                    "     (mentindo se for preciso; wilds não contam).",
                    "     Desafias um a um: mentira recolhe e compra 1;",
                    "     ao apanhares uma verdade, essa e as restantes",
                    "     safam-se e descartam. Quem ficar sem cartas",
                    "     assim, vence (vários podem vencer juntos).",
                    "🛒 Sem jogada, compras 1; se servir (ou for",
                    "     mentirosa), podes jogá-la já ou guardar.",
                    "📣 Com 1 carta, toca em UM! Esquecido e apanhado",
                    "     = compras 2. Apanha também os distraídos.",
                    "🏆 Pontos: números = valor; ações = 20; +4 e",
                    "     Desafio = 50. Vencedor soma as cartas dos",
                    "     outros. Partida até 500 ou ronda rápida.",
                    "💡 Botão Sugestão ajuda — incluindo bluff calculado.",
                    "     Cores têm símbolos: ● vermelho, ▲ amarelo,",
                    "     ■ verde, ◆ azul.",
            };
            float y = dp(86) - rulesScroll;
            for (String line : lines) {
                if (y > dp(60) && y < h - dp(84)) {
                    text(canvas, line, dp(24), y, 15, CREAM, Paint.Align.LEFT, false);
                }
                y += dp(25);
            }
            addBtn("back", "← Voltar", dp(22), h - dp(72), w - dp(44), dp(52), true, 1);
        }

        // ------------------------------------------------------------ mesa

        private void drawGame(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            // barra superior
            text(canvas, "UM! MENTIROSO", dp(16), dp(34), 16, CREAM, Paint.Align.LEFT, true);
            String modeLabel = quickMode ? "Ronda rápida" : "Até 500 · Ronda " + round;
            text(canvas, modeLabel, w / 2, dp(34), 13.5f, 0xFFC9D6F2, Paint.Align.CENTER, false);
            addBtn("pause", "⏸", w - dp(58), dp(12), dp(44), dp(40), overlay == OV_NONE, 0);

            // pontuações
            float chipY = dp(58);
            float chipW = (w - dp(24) - dp(6) * (players.size() - 1)) / players.size();
            for (int i = 0; i < players.size(); i++) {
                Player p = players.get(i);
                RectF chip = new RectF(dp(12) + i * (chipW + dp(6)), chipY,
                        dp(12) + i * (chipW + dp(6)) + chipW, chipY + dp(30));
                boolean turn = i == currentPlayer && !roundOver;
                pill(canvas, chip, turn ? 0xFFFFC94D : 0x553A4763, turn ? 0 : 0xFF5A6B8C);
                text(canvas, p.name + "  " + p.totalScore, chip.centerX(),
                        chip.centerY() + dp(5), 13, turn ? INK : CREAM, Paint.Align.CENTER, true);
            }

            drawOpponents(canvas);
            drawTable(canvas);
            drawMessage(canvas);
            drawActionButtons(canvas);
            drawHand(canvas);
            drawAnimation(canvas);
        }

        private void drawOpponents(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float[][] pos = opponentPositions();
            for (int i = 1; i < players.size(); i++) {
                Player p = players.get(i);
                float cx = pos[i - 1][0] * w;
                float cy = pos[i - 1][1] * h;
                boolean turn = i == currentPlayer && !roundOver;
                // versos em leque (nunca faces)
                float bw = dp(34), bh = bw * 1.45f;
                int backs = Math.min(5, Math.max(1, p.hand.size()));
                for (int b = 0; b < backs; b++) {
                    float bx = cx + (b - (backs - 1) / 2f) * dp(13);
                    canvas.save();
                    canvas.rotate((b - (backs - 1) / 2f) * 9, bx, cy + bh * 0.7f);
                    drawCardBack(canvas, bx - bw / 2, cy - bh / 2 + dp(16), bw, bh);
                    canvas.restore();
                }
                // avatar
                float ar = dp(24);
                float ay = cy - bh / 2 - dp(8);
                if (turn) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(dp(3.5f));
                    paint.setColor(GOLD);
                    canvas.drawCircle(cx, ay, ar + dp(4) + (float) Math.sin(System.currentTimeMillis() / 220.0) * dp(1.6f), paint);
                    paint.setStyle(Paint.Style.FILL);
                }
                paint.setColor(p.avatarColor);
                canvas.drawCircle(cx, ay, ar, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(2.4f));
                paint.setColor(Color.WHITE);
                canvas.drawCircle(cx, ay, ar, paint);
                paint.setStyle(Paint.Style.FILL);
                text(canvas, p.name.substring(0, 1), cx, ay + dp(8), 19, Color.WHITE,
                        Paint.Align.CENTER, true);
                text(canvas, p.name, cx, cy + bh / 2 + dp(34), 14.5f, CREAM,
                        Paint.Align.CENTER, true);
                // contagem
                RectF badge = new RectF(cx - dp(30), cy + bh / 2 + dp(40), cx + dp(30), cy + bh / 2 + dp(64));
                pill(canvas, badge, p.hand.size() == 1 ? 0xFFD62839 : 0xAA14213D, 0xFF5A6B8C);
                text(canvas, p.hand.size() + (p.hand.size() == 1 ? " carta" : " cartas"),
                        cx, badge.centerY() + dp(5), 12.5f, Color.WHITE, Paint.Align.CENTER, true);
                if (p.hand.size() == 1 && p.saidUno) {
                    RectF bubble = new RectF(cx + dp(22), ay - dp(38), cx + dp(86), ay - dp(10));
                    pill(canvas, bubble, GOLD, 0);
                    text(canvas, "UM!", bubble.centerX(), bubble.centerY() + dp(6), 15, INK,
                            Paint.Align.CENTER, true);
                }
                if (turn && botScheduled) {
                    String dots = (System.currentTimeMillis() / 350) % 3 == 0 ? "." : (System.currentTimeMillis() / 350) % 3 == 1 ? ".." : "...";
                    text(canvas, "a pensar" + dots, cx, badge.bottom + dp(18), 12,
                            0xFFC9D6F2, Paint.Align.CENTER, false);
                }
            }
        }

        private void drawTable(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h * 0.47f;
            // mesa oval
            RectF table = new RectF(dp(14), cy - h * 0.135f, w - dp(14), cy + h * 0.135f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x2EFFFFFF);
            canvas.drawOval(table, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(0x66FFC94D);
            canvas.drawOval(table, paint);
            paint.setStyle(Paint.Style.FILL);

            float cardW = Math.min(dp(94), w * 0.245f);
            float cardH = cardW * 1.45f;
            float[] drawA = pileAnchor(true);
            float[] discA = pileAnchor(false);

            // monte de compra
            boolean canDraw = currentPlayer == 0 && overlay == OV_NONE && !roundOver;
            if (canDraw) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(3));
                paint.setColor(GOLD);
                canvas.drawRoundRect(new RectF(drawA[0] - cardW / 2 - dp(5), cy - cardH / 2 - dp(5),
                        drawA[0] + cardW / 2 + dp(5), cy + cardH / 2 + dp(5)), dp(16), dp(16), paint);
                paint.setStyle(Paint.Style.FILL);
            }
            drawCardBack(canvas, drawA[0] - cardW / 2, cy - cardH / 2, cardW, cardH);
            text(canvas, "Comprar · " + drawPile.size(), drawA[0], cy + cardH / 2 + dp(22),
                    12.5f, 0xFFC9D6F2, Paint.Align.CENTER, false);

            // descarte (esconde o topo enquanto ele voa)
            Card top = topCard();
            Card shown = top;
            if (animCard != null && top != null && animCard.id == top.id
                    && System.currentTimeMillis() - animStart < ANIM_MS) {
                shown = discardPile.size() >= 2 ? discardPile.get(discardPile.size() - 2) : null;
            }
            boolean hideTop = topFaceDown && shown != null && top != null && shown.id == top.id;
            if (shown != null) {
                canvas.save();
                canvas.rotate(-4, discA[0], cy);
                if (hideTop) {
                    drawCardBack(canvas, discA[0] - cardW / 2, cy - cardH / 2, cardW, cardH);
                } else {
                    drawCard(canvas, shown, discA[0] - cardW / 2, cy - cardH / 2, cardW, cardH, false, false);
                }
                canvas.restore();
            }
            if (hideTop && topClaim != null) {
                RectF claimPill = new RectF(discA[0] - dp(72), cy + cardH / 2 + dp(8),
                        discA[0] + dp(72), cy + cardH / 2 + dp(38));
                pill(canvas, claimPill, 0xFF7B2D8B, GOLD);
                text(canvas, "🤥 «" + topClaim.name() + "»", discA[0],
                        claimPill.centerY() + dp(5), 12.5f, Color.WHITE, Paint.Align.CENTER, true);
            } else {
                text(canvas, "Descarte", discA[0], cy + cardH / 2 + dp(22), 12.5f,
                        0xFFC9D6F2, Paint.Align.CENTER, false);
            }

            // direção + cor atual, entre os montes
            text(canvas, direction == 1 ? "↻" : "↺", cx, cy - dp(6), 34, GOLD,
                    Paint.Align.CENTER, true);
            RectF chip = new RectF(cx - dp(58), cy + dp(14), cx + dp(58), cy + dp(46));
            pill(canvas, chip, colorValue(currentColor), Color.WHITE);
            int chipText = currentColor == Card.Color.YELLOW ? INK : Color.WHITE;
            text(canvas, shapeFor(currentColor) + " " + currentColor.label, cx,
                    chip.centerY() + dp(6), 14, chipText, Paint.Align.CENTER, true);
        }

        private void drawMessage(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            RectF box = new RectF(dp(14), h * 0.615f, w - dp(14), h * 0.615f + dp(58));
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xCC14213D);
            canvas.drawRoundRect(box, dp(16), dp(16), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.4f));
            paint.setColor(0xFF5A6B8C);
            canvas.drawRoundRect(box, dp(16), dp(16), paint);
            paint.setStyle(Paint.Style.FILL);
            drawWrapped(canvas, message, box.left + dp(14), box.top + dp(24),
                    box.width() - dp(28), 14.5f, CREAM, false, dp(20));
        }

        private void drawActionButtons(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float y = h * 0.615f + dp(68);
            float bh = dp(50);
            boolean myTurn = currentPlayer == 0 && overlay == OV_NONE && !roundOver;
            float x = dp(14);
            float totalW = w - dp(28);
            float gap = dp(8);
            float bw = (totalW - gap * 2) / 3f;
            addBtn("draw", "🛒 Comprar", x, y, bw, bh, myTurn, 0);
            addBtn("suggest", "💡 Sugestão", x + bw + gap, y, bw, bh, myTurn, 0);
            if (unoCatchBot >= 0) {
                addBtn("catch", "📣 Apanhar!", x + (bw + gap) * 2, y, bw, bh, true, 2);
            } else {
                boolean unoEnabled = humanUnoPending
                        || (myTurn && players.get(0).hand.size() <= 2);
                addBtn("uno", "UM!", x + (bw + gap) * 2, y, bw, bh, unoEnabled,
                        humanUnoPending ? 2 : 1);
            }
        }

        private List<RectF> computeHandRects() {
            float w = getWidth(), h = getHeight();
            List<Card> hand = players.get(0).hand;
            List<RectF> rects = new ArrayList<RectF>();
            float cardW = Math.min(Math.min(dp(82), w * 0.22f), h * 0.165f);
            float cardH = cardW * 1.45f;
            float bottom = h - dp(12);
            float top = bottom - cardH;
            int n = hand.size();
            if (n == 0) return rects;
            float avail = w - dp(24);
            float step = n == 1 ? 0 : Math.min(dp(52), (avail - cardW) / (n - 1));
            step = Math.max(dp(30), step);
            float totalW = cardW + step * (n - 1);
            float maxScroll = Math.max(0, totalW - avail);
            handScroll = Math.max(0, Math.min(maxScroll, handScroll));
            float startX = totalW <= avail ? (w - totalW) / 2f : dp(12) - handScroll;
            boolean myTurn = currentPlayer == 0 && overlay == OV_NONE && !roundOver;
            for (int i = 0; i < n; i++) {
                Card c = hand.get(i);
                boolean playable = myTurn && GameEngine.canPlay(c, topClaim, currentColor);
                float lift = playable ? dp(16) : 0;
                if (c.id == suggestedCardId) lift += dp(10);
                float x = startX + i * step;
                rects.add(new RectF(x, top - lift, x + cardW, bottom - lift));
            }
            return rects;
        }

        private void drawHand(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            List<Card> hand = players.get(0).hand;
            boolean myTurn = currentPlayer == 0 && overlay == OV_NONE && !roundOver;
            text(canvas, myTurn ? "As tuas cartas — 🤥 = mentirosa (virada para baixo)"
                            : "As tuas cartas (" + hand.size() + ")",
                    w / 2, h * 0.615f + dp(132), 13.5f,
                    myTurn ? GOLD : 0xFFC9D6F2, Paint.Align.CENTER, true);
            handRects.clear();
            handRects.addAll(computeHandRects());
            for (int i = 0; i < hand.size(); i++) {
                Card c = hand.get(i);
                RectF r = handRects.get(i);
                boolean playable = myTurn && GameEngine.canPlay(c, topClaim, currentColor);
                boolean dim = myTurn && !playable;
                boolean highlighted = c.id == suggestedCardId
                        || (drawnCard != null && c.id == drawnCard.id);
                drawCard(canvas, c, r.left, r.top, r.width(), r.height(), dim, highlighted);
            }
        }

        private void drawAnimation(Canvas canvas) {
            long elapsed = System.currentTimeMillis() - animStart;
            if (elapsed >= ANIM_MS || (animCard == null && !animBack)) return;
            float t = Math.min(1f, elapsed / (float) ANIM_MS);
            float eased = 1f - (1f - t) * (1f - t);
            float x = animFromX + (animToX - animFromX) * eased;
            float y = animFromY + (animToY - animFromY) * eased
                    - (float) Math.sin(t * Math.PI) * dp(26);
            float cw = Math.min(dp(88), getWidth() * 0.23f);
            float ch = cw * 1.45f;
            canvas.save();
            canvas.rotate((t - 0.5f) * 14, x, y);
            if (animBack) drawCardBack(canvas, x - cw / 2, y - ch / 2, cw, ch);
            else if (animCard != null) drawCard(canvas, animCard, x - cw / 2, y - ch / 2, cw, ch, false, false);
            canvas.restore();
        }

        // ------------------------------------------------------------ fim de ronda/jogo

        private void drawRoundEnd(Canvas canvas, boolean gameEnd) {
            float w = getWidth(), h = getHeight();
            int champion = championIndex();
            String title = gameEnd
                    ? (champion == 0 ? "🏆 Ganhaste a partida!" : "🏆 " + players.get(champion).name + " ganhou a partida")
                    : (roundWinner == 0 ? "🎉 Venceste a ronda " + round + "!"
                            : players.get(roundWinner).name + " venceu a ronda " + round);
            drawWrapped(canvas, title, dp(24), h * 0.14f, w - dp(48), 27, CREAM, true, dp(34));
            text(canvas, "+" + roundPoints + " pontos nesta ronda", w / 2, h * 0.14f + dp(76),
                    16, GOLD, Paint.Align.CENTER, true);

            float y = h * 0.30f;
            RectF panel = new RectF(dp(22), y, w - dp(22), y + dp(56) * players.size() + dp(24));
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xCC14213D);
            canvas.drawRoundRect(panel, dp(20), dp(20), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.6f));
            paint.setColor(0xFF5A6B8C);
            canvas.drawRoundRect(panel, dp(20), dp(20), paint);
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < players.size(); i++) {
                Player p = players.get(i);
                float rowY = y + dp(20) + i * dp(56);
                paint.setColor(p.avatarColor);
                canvas.drawCircle(dp(58), rowY + dp(18), dp(17), paint);
                text(canvas, p.name.substring(0, 1), dp(58), rowY + dp(25), 15, Color.WHITE,
                        Paint.Align.CENTER, true);
                String suffix = i == roundWinner ? "  👑" : "";
                text(canvas, p.name + suffix, dp(88), rowY + dp(25), 17, CREAM,
                        Paint.Align.LEFT, true);
                text(canvas, String.valueOf(p.totalScore), w - dp(48), rowY + dp(25), 19,
                        GOLD, Paint.Align.RIGHT, true);
            }
            float by = panel.bottom + dp(26);
            if (gameEnd) {
                addBtn("again", "▶ Nova partida", dp(22), by, w - dp(44), dp(58), true, 1);
                addBtn("menu", "Menu", dp(22), by + dp(70), w - dp(44), dp(50), true, 0);
                text(canvas, "Partidas: " + statMatches + "  ·  Vitórias: " + statWins
                                + "  ·  Rondas vencidas: " + statRoundsWon,
                        w / 2, by + dp(152), 13.5f, 0xFF9FB0CC, Paint.Align.CENTER, false);
            } else {
                addBtn("nextRound", "▶ Ronda " + (round + 1), dp(22), by, w - dp(44), dp(58), true, 1);
                addBtn("menu", "Menu", dp(22), by + dp(70), w - dp(44), dp(50), true, 0);
            }
        }

        // ------------------------------------------------------------ overlays

        private void drawOverlay(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xAA060D1F);
            canvas.drawRect(0, 0, w, h, paint);
            float pw = Math.min(w - dp(36), dp(380));
            float px = (w - pw) / 2f;

            if (overlay == OV_COLOR) {
                float ph = dp(320);
                float py = (h - ph) / 2f;
                panel(canvas, px, py, pw, ph);
                text(canvas, "Escolhe a cor", w / 2, py + dp(48), 24, CREAM,
                        Paint.Align.CENTER, true);
                Card.Color[] colors = {Card.Color.RED, Card.Color.YELLOW, Card.Color.GREEN, Card.Color.BLUE};
                float bw = (pw - dp(48)) / 2f, bh = dp(92);
                for (int i = 0; i < 4; i++) {
                    float bx = px + dp(16) + (i % 2) * (bw + dp(16));
                    float by = py + dp(72) + (i / 2) * (bh + dp(16));
                    buttons.add(new Btn("color" + i, shapeFor(colors[i]) + " " + colors[i].label,
                            new RectF(bx, by, bx + bw, by + bh), true, 10 + i));
                }
                addBtn("colorCancel", "Cancelar", px + dp(16), py + ph - dp(58), pw - dp(32), dp(44),
                        true, 0);
            } else if (overlay == OV_CHALLENGE) {
                float ph = dp(320);
                float py = (h - ph) / 2f;
                panel(canvas, px, py, pw, ph);
                text(canvas, "🤥 Verdade ou mentira?", w / 2, py + dp(48), 23, CREAM,
                        Paint.Align.CENTER, true);
                if (liarPlayer >= 0 && liarClaim != null) {
                    drawWrapped(canvas, players.get(liarPlayer).name
                                    + " jogou virada para baixo e diz: «" + liarClaim.name() + "». "
                                    + "Se desafiares e for mentira, recolhe a carta e compra 1. "
                                    + "Se for verdade, compras tu 1.",
                            px + dp(22), py + dp(86), pw - dp(44), 15, 0xFFC9D6F2, false, dp(21));
                }
                addBtn("challenge", "⚔ Desafiar!", px + dp(16), py + ph - dp(124), pw - dp(32), dp(52), true, 2);
                addBtn("accept", "Aceitar o anúncio", px + dp(16), py + ph - dp(62), pw - dp(32), dp(52), true, 1);
            } else if (overlay == OV_CLAIM) {
                int n = claimOptions.size();
                float ph = dp(120) + n * dp(54);
                float py = Math.max(dp(16), (h - ph) / 2f);
                panel(canvas, px, py, pw, ph);
                text(canvas, "🤥 O que dizes que é?", w / 2, py + dp(44), 22, CREAM,
                        Paint.Align.CENTER, true);
                if (pendingClaimCard != null) {
                    text(canvas, "A tua carta real: " + pendingClaimCard.name() + " (só tu sabes)",
                            w / 2, py + dp(72), 13.5f, GOLD, Paint.Align.CENTER, true);
                }
                for (int i = 0; i < n; i++) {
                    GameEngine.Claim c = claimOptions.get(i);
                    boolean truth = pendingClaimCard != null
                            && GameEngine.isTruth(pendingClaimCard, c);
                    addBtn("claim" + i, "«" + c.name() + "»" + (truth ? "  ✓ verdade" : "  🤥 bluff"),
                            px + dp(16), py + dp(88) + i * dp(54), pw - dp(32), dp(46),
                            true, truth ? 1 : 0);
                }
                addBtn("claimCancel", "Cancelar", px + dp(16), py + ph - dp(58), pw - dp(32), dp(44), true, 0);
            } else if (overlay == OV_SWAP) {
                int n = players.size() - 1;
                float ph = dp(110) + n * dp(60);
                float py = (h - ph) / 2f;
                panel(canvas, px, py, pw, ph);
                text(canvas, "🔀 Trocar de mão com…", w / 2, py + dp(46), 22, CREAM,
                        Paint.Align.CENTER, true);
                int row = 0;
                for (int i = 1; i < players.size(); i++) {
                    addBtn("swap" + i, players.get(i).name + "  (" + players.get(i).hand.size() + " cartas)",
                            px + dp(16), py + dp(66) + row * dp(60), pw - dp(32), dp(52), true, 0);
                    row++;
                }
            } else if (overlay == OV_WC_PICK) {
                List<Card> hand = players.get(0).hand;
                int n = hand.size();
                float ph = Math.min(h - dp(32), dp(130) + ((n + 1) / 2) * dp(54));
                float py = Math.max(dp(16), (h - ph) / 2f);
                panel(canvas, px, py, pw, ph);
                text(canvas, "◉ Põe uma carta virada para baixo", w / 2, py + dp(42), 19, CREAM,
                        Paint.Align.CENTER, true);
                text(canvas, "Dizes que é " + (wcColor != null ? wcColor.label : "") + "… verdade ou bluff?",
                        w / 2, py + dp(68), 13.5f, GOLD, Paint.Align.CENTER, true);
                float bw = (pw - dp(44)) / 2f;
                for (int i = 0; i < n; i++) {
                    Card c = hand.get(i);
                    boolean truth = wcColor != null && GameEngine.faceDownIsTruth(c, wcColor);
                    addBtn("wcpick" + i, c.name() + (c.liar ? " 🤥" : "") + (truth ? " ✓" : ""),
                            px + dp(16) + (i % 2) * (bw + dp(12)),
                            py + dp(84) + (i / 2) * dp(54), bw, dp(46), true, truth ? 1 : 0);
                }
            } else if (overlay == OV_WC_CHALLENGE) {
                int n = 0;
                for (int i = 0; i < players.size(); i++) {
                    if (i != wcPlayer && wcCards != null && wcCards[i] != null && !wcResolved[i]) n++;
                }
                float ph = dp(170) + n * dp(60);
                float py = Math.max(dp(16), (h - ph) / 2f);
                panel(canvas, px, py, pw, ph);
                text(canvas, "◉ Quem desafias?", w / 2, py + dp(44), 22, CREAM,
                        Paint.Align.CENTER, true);
                drawWrapped(canvas, "Mentira recolhe e compra 1. Se apanhares uma verdade, "
                                + "essa pessoa e as restantes safam-se.",
                        px + dp(22), py + dp(74), pw - dp(44), 13.5f, 0xFFC9D6F2, false, dp(19));
                int row = 0;
                for (int i = 0; i < players.size(); i++) {
                    if (i == wcPlayer || wcCards == null || wcCards[i] == null || wcResolved[i]) continue;
                    addBtn("wcchal" + i, "⚔ " + players.get(i).name + " diz «" + wcClaims[i].name() + "»",
                            px + dp(16), py + dp(116) + row * dp(60), pw - dp(32), dp(52), true, 2);
                    row++;
                }
                addBtn("wcstop", "Não desafiar mais", px + dp(16), py + ph - dp(62), pw - dp(32), dp(52), true, 1);
            } else if (overlay == OV_DRAW_CHOICE) {
                float ph = dp(380);
                float py = (h - ph) / 2f;
                panel(canvas, px, py, pw, ph);
                text(canvas, "Carta comprada", w / 2, py + dp(46), 23, CREAM,
                        Paint.Align.CENTER, true);
                if (drawnCard != null) {
                    float cw = dp(104), ch = cw * 1.45f;
                    drawCard(canvas, drawnCard, w / 2 - cw / 2, py + dp(62), cw, ch, false, true);
                }
                addBtn("drawPlay", "▶ Jogar esta carta", px + dp(16), py + ph - dp(124), pw - dp(32), dp(52), true, 1);
                addBtn("drawPass", "Guardar e passar", px + dp(16), py + ph - dp(62), pw - dp(32), dp(52), true, 0);
            } else if (overlay == OV_PAUSE) {
                float ph = dp(360);
                float py = (h - ph) / 2f;
                panel(canvas, px, py, pw, ph);
                text(canvas, "Pausa", w / 2, py + dp(50), 26, CREAM, Paint.Align.CENTER, true);
                addBtn("resume", "▶ Continuar", px + dp(16), py + dp(76), pw - dp(32), dp(54), true, 1);
                addBtn("restart", "↻ Reiniciar partida", px + dp(16), py + dp(142), pw - dp(32), dp(54), true, 0);
                addBtn("pauseSound", soundOn ? "🔊 Som: ligado" : "🔇 Som: desligado",
                        px + dp(16), py + dp(208), pw - dp(32), dp(54), true, 0);
                addBtn("menu", "Menu principal", px + dp(16), py + dp(274), pw - dp(32), dp(54), true, 0);
            }
        }

        private void panel(Canvas canvas, float x, float y, float w, float h) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xF214213D);
            canvas.drawRoundRect(new RectF(x, y, x + w, y + h), dp(24), dp(24), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(GOLD);
            canvas.drawRoundRect(new RectF(x, y, x + w, y + h), dp(24), dp(24), paint);
            paint.setStyle(Paint.Style.FILL);
        }

        // ------------------------------------------------------------ cartas

        private int colorValue(Card.Color c) {
            switch (c) {
                case RED: return 0xFFD62839;
                case YELLOW: return 0xFFF5B000;
                case GREEN: return 0xFF20A054;
                case BLUE: return 0xFF1E6EC8;
                default: return 0xFF14213D;
            }
        }

        private String shapeFor(Card.Color c) {
            switch (c) {
                case RED: return "●";
                case YELLOW: return "▲";
                case GREEN: return "■";
                case BLUE: return "◆";
                default: return "✦";
            }
        }

        private void drawCard(Canvas canvas, Card card, float x, float y, float w, float h,
                              boolean dim, boolean highlighted) {
            float radius = w * 0.14f;
            // sombra
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x66000000);
            canvas.drawRoundRect(new RectF(x + dp(2), y + dp(4), x + w + dp(2), y + h + dp(4)),
                    radius, radius, paint);
            // moldura branca
            paint.setColor(Color.WHITE);
            canvas.drawRoundRect(new RectF(x, y, x + w, y + h), radius, radius, paint);
            float inset = w * 0.07f;
            RectF inner = new RectF(x + inset, y + inset, x + w - inset, y + h - inset);
            if (card.isWild()) {
                // quatro segmentos de cor
                canvas.save();
                Path clip = new Path();
                clip.addRoundRect(inner, radius * 0.8f, radius * 0.8f, Path.Direction.CW);
                canvas.clipPath(clip);
                Card.Color[] cols = {Card.Color.RED, Card.Color.YELLOW, Card.Color.GREEN, Card.Color.BLUE};
                canvas.drawRect(inner.left, inner.top, inner.centerX(), inner.centerY(),
                        fillPaint(colorValue(cols[0])));
                canvas.drawRect(inner.centerX(), inner.top, inner.right, inner.centerY(),
                        fillPaint(colorValue(cols[1])));
                canvas.drawRect(inner.left, inner.centerY(), inner.centerX(), inner.bottom,
                        fillPaint(colorValue(cols[2])));
                canvas.drawRect(inner.centerX(), inner.centerY(), inner.right, inner.bottom,
                        fillPaint(colorValue(cols[3])));
                canvas.restore();
            } else {
                paint.setColor(colorValue(card.color));
                canvas.drawRoundRect(inner, radius * 0.8f, radius * 0.8f, paint);
            }
            // oval diagonal original
            canvas.save();
            canvas.rotate(-24, x + w / 2, y + h / 2);
            paint.setColor(Color.WHITE);
            canvas.drawOval(new RectF(x + w * 0.10f, y + h * 0.22f, x + w * 0.90f, y + h * 0.78f), paint);
            canvas.restore();

            int symbolColor = card.isWild() ? INK : colorValue(card.color);
            drawSymbol(canvas, card, x + w / 2, y + h / 2, w * 0.52f, symbolColor);
            // índices nos cantos + símbolo de forma da cor
            int cornerColor = card.color == Card.Color.YELLOW ? INK : Color.WHITE;
            if (card.isWild()) cornerColor = Color.WHITE;
            text(canvas, card.symbol(), x + w * 0.20f, y + h * 0.16f, Math.max(11, w / dp(4.6f)),
                    cornerColor, Paint.Align.CENTER, true);
            canvas.save();
            canvas.rotate(180, x + w / 2, y + h / 2);
            text(canvas, card.symbol(), x + w * 0.20f, y + h * 0.16f, Math.max(11, w / dp(4.6f)),
                    cornerColor, Paint.Align.CENTER, true);
            canvas.restore();
            if (!card.isWild()) {
                text(canvas, shapeFor(card.color), x + w * 0.82f, y + h * 0.15f,
                        Math.max(9, w / dp(6.5f)), cornerColor, Paint.Align.CENTER, true);
            }
            if (card.liar) {
                // círculo branco nos cantos + faixa: marca de carta mentirosa
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.WHITE);
                canvas.drawCircle(x + w * 0.86f, y + h * 0.10f, w * 0.085f, paint);
                paint.setColor(0xFF7B2D8B);
                canvas.drawCircle(x + w * 0.86f, y + h * 0.10f, w * 0.05f, paint);
                if (w > dp(52)) {
                    RectF strip = new RectF(x + w * 0.10f, y + h * 0.845f, x + w * 0.90f, y + h * 0.945f);
                    pill(canvas, strip, 0xFF7B2D8B, 0);
                    text(canvas, "🤥 MENTIROSA", x + w / 2, strip.centerY() + h * 0.028f,
                            Math.max(8, w / dp(7.2f)), Color.WHITE, Paint.Align.CENTER, true);
                }
            }
            if (dim) {
                paint.setColor(0x7A0B1D3A);
                canvas.drawRoundRect(new RectF(x, y, x + w, y + h), radius, radius, paint);
            }
            if (highlighted) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(3.4f));
                paint.setColor(GOLD);
                canvas.drawRoundRect(new RectF(x - dp(2), y - dp(2), x + w + dp(2), y + h + dp(2)),
                        radius, radius, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }

        private Paint fillPaint(int color) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.FILL);
            p.setColor(color);
            return p;
        }

        private void drawSymbol(Canvas canvas, Card card, float cx, float cy, float size, int color) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            switch (card.kind) {
                case SKIP: {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(size * 0.16f);
                    canvas.drawCircle(cx, cy, size * 0.42f, paint);
                    float d = size * 0.30f;
                    canvas.drawLine(cx - d, cy + d, cx + d, cy - d, paint);
                    paint.setStyle(Paint.Style.FILL);
                    break;
                }
                case REVERSE: {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(size * 0.13f);
                    paint.setStrokeCap(Paint.Cap.ROUND);
                    float aw = size * 0.44f, ah = size * 0.24f;
                    canvas.drawLine(cx - aw, cy - ah, cx + aw, cy - ah, paint);
                    canvas.drawLine(cx + aw, cy - ah, cx + aw - size * 0.20f, cy - ah - size * 0.16f, paint);
                    canvas.drawLine(cx + aw, cy - ah, cx + aw - size * 0.20f, cy - ah + size * 0.16f, paint);
                    canvas.drawLine(cx + aw, cy + ah, cx - aw, cy + ah, paint);
                    canvas.drawLine(cx - aw, cy + ah, cx - aw + size * 0.20f, cy + ah - size * 0.16f, paint);
                    canvas.drawLine(cx - aw, cy + ah, cx - aw + size * 0.20f, cy + ah + size * 0.16f, paint);
                    paint.setStrokeCap(Paint.Cap.BUTT);
                    paint.setStyle(Paint.Style.FILL);
                    break;
                }
                case WILD_CHALLENGE: {
                    // estrela de quatro pontas com segmentos de cor
                    Card.Color[] cols = {Card.Color.RED, Card.Color.YELLOW, Card.Color.GREEN, Card.Color.BLUE};
                    for (int i = 0; i < 4; i++) {
                        paint.setColor(colorValue(cols[i]));
                        Path p = new Path();
                        double a = Math.toRadians(i * 90 - 90);
                        double a1 = a - Math.toRadians(24), a2 = a + Math.toRadians(24);
                        p.moveTo(cx, cy);
                        p.lineTo(cx + (float) Math.cos(a1) * size * 0.30f,
                                cy + (float) Math.sin(a1) * size * 0.30f);
                        p.lineTo(cx + (float) Math.cos(a) * size * 0.62f,
                                cy + (float) Math.sin(a) * size * 0.62f);
                        p.lineTo(cx + (float) Math.cos(a2) * size * 0.30f,
                                cy + (float) Math.sin(a2) * size * 0.30f);
                        p.close();
                        canvas.drawPath(p, paint);
                    }
                    break;
                }
                default: {
                    String s = card.symbol();
                    float textSize = size * (s.length() == 1 ? 1.05f : 0.82f);
                    paint.setTextSize(textSize);
                    paint.setTypeface(Typeface.DEFAULT_BOLD);
                    paint.setTextAlign(Paint.Align.CENTER);
                    paint.setColor(color);
                    canvas.drawText(s, cx, cy + textSize * 0.36f, paint);
                    paint.setTextAlign(Paint.Align.LEFT);
                    break;
                }
            }
        }

        private void drawCardBack(Canvas canvas, float x, float y, float w, float h) {
            float radius = w * 0.14f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x66000000);
            canvas.drawRoundRect(new RectF(x + dp(2), y + dp(3), x + w + dp(2), y + h + dp(3)),
                    radius, radius, paint);
            paint.setColor(Color.WHITE);
            canvas.drawRoundRect(new RectF(x, y, x + w, y + h), radius, radius, paint);
            float inset = w * 0.07f;
            RectF inner = new RectF(x + inset, y + inset, x + w - inset, y + h - inset);
            LinearGradient grad = new LinearGradient(inner.left, inner.top, inner.right, inner.bottom,
                    new int[]{0xFF16294D, 0xFF0E3B2E}, null, Shader.TileMode.CLAMP);
            paint.setShader(grad);
            canvas.drawRoundRect(inner, radius * 0.8f, radius * 0.8f, paint);
            paint.setShader(null);
            // oval dourada + UM!
            canvas.save();
            canvas.rotate(-24, x + w / 2, y + h / 2);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(dp(1.6f), w * 0.035f));
            paint.setColor(GOLD);
            canvas.drawOval(new RectF(x + w * 0.14f, y + h * 0.26f, x + w * 0.86f, y + h * 0.74f), paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.restore();
            if (w > dp(44)) {
                text(canvas, "UM!", x + w / 2, y + h / 2 + dp(7), Math.max(12, w / dp(3.4f)),
                        GOLD, Paint.Align.CENTER, true);
            }
        }

        // ------------------------------------------------------------ toque

        @Override public boolean onTouchEvent(MotionEvent event) {
            float x = event.getX(), y = event.getY();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = lastTouchX = x;
                    downY = lastTouchY = y;
                    dragged = false;
                    downInHand = screen == SCR_GAME && overlay == OV_NONE
                            && y > getHeight() - dp(170);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (screen == SCR_RULES) {
                        if (Math.abs(y - downY) > dp(6)) dragged = true;
                        rulesScroll = Math.max(0, Math.min(dp(620),
                                rulesScroll - (y - lastTouchY)));
                        invalidate();
                    } else if (downInHand) {
                        float dx = x - lastTouchX;
                        if (Math.abs(x - downX) > dp(10)) dragged = true;
                        if (dragged) {
                            handScroll -= dx;
                            computeHandRects(); // aplica limites
                            invalidate();
                        }
                    }
                    lastTouchX = x;
                    lastTouchY = y;
                    return true;
                case MotionEvent.ACTION_UP:
                    if (dragged) { dragged = false; return true; }
                    handleTap(x, y);
                    return true;
                default:
                    return super.onTouchEvent(event);
            }
        }

        private void handleTap(float x, float y) {
            // botões primeiro (os últimos desenhados estão por cima)
            for (int i = buttons.size() - 1; i >= 0; i--) {
                Btn b = buttons.get(i);
                if (b.enabled && b.rect.contains(x, y)) {
                    onButton(b.id);
                    invalidate();
                    return;
                }
            }
            if (screen != SCR_GAME || overlay != OV_NONE) return;
            // monte de compra
            float[] drawA = pileAnchor(true);
            float cardW = Math.min(dp(94), getWidth() * 0.245f);
            float cardH = cardW * 1.45f;
            if (Math.abs(x - drawA[0]) < cardW / 2 + dp(8)
                    && Math.abs(y - getHeight() * 0.47f) < cardH / 2 + dp(8)) {
                humanDraw();
                return;
            }
            // cartas da mão (a da direita está por cima)
            List<RectF> rects = computeHandRects();
            List<Card> hand = players.get(0).hand;
            for (int i = Math.min(rects.size(), hand.size()) - 1; i >= 0; i--) {
                if (rects.get(i).contains(x, y)) {
                    humanPlay(hand.get(i));
                    return;
                }
            }
        }

        private void onButton(String id) {
            if (id.startsWith("opp")) {
                opponents = Integer.parseInt(id.substring(3)) + 1;
                savePrefs();
            } else if (id.startsWith("diff")) {
                difficulty = Integer.parseInt(id.substring(4));
                savePrefs();
            } else if (id.equals("mode0")) { quickMode = true; savePrefs(); }
            else if (id.equals("mode1")) { quickMode = false; savePrefs(); }
            else if (id.equals("sound0")) { soundOn = true; savePrefs(); soundPlay(); }
            else if (id.equals("sound1")) { soundOn = false; savePrefs(); }
            else if (id.equals("play") || id.equals("again") || id.equals("restart")) {
                overlay = OV_NONE;
                startMatch();
            } else if (id.equals("rules")) { screen = SCR_RULES; rulesScroll = 0; }
            else if (id.equals("back")) { screen = SCR_MENU; }
            else if (id.equals("menu")) {
                generation++;
                overlay = OV_NONE;
                screen = SCR_MENU;
            } else if (id.equals("nextRound")) {
                round++;
                startRound();
            } else if (id.equals("pause")) { overlay = OV_PAUSE; }
            else if (id.equals("resume")) { overlay = OV_NONE; scheduleTurn(); }
            else if (id.equals("pauseSound")) { soundOn = !soundOn; savePrefs(); }
            else if (id.equals("draw")) { humanDraw(); }
            else if (id.equals("suggest")) { doSuggestion(); }
            else if (id.equals("uno")) { onUnoButton(); }
            else if (id.equals("catch")) { onCatchButton(); }
            else if (id.startsWith("color") && !id.equals("colorCancel")) {
                int idx = Integer.parseInt(id.substring(5));
                Card.Color[] colors = {Card.Color.RED, Card.Color.YELLOW, Card.Color.GREEN, Card.Color.BLUE};
                onColorChosen(colors[idx]);
            } else if (id.equals("colorCancel")) {
                overlay = OV_NONE;
                pendingWildCard = null;
                pendingClaimCard = null;
                pendingClaim = null;
            } else if (id.equals("challenge")) {
                resolveLiarChallenge(0);
            } else if (id.equals("accept")) {
                humanAcceptsLiar();
            } else if (id.startsWith("claim") && !id.equals("claimCancel")) {
                int idx = Integer.parseInt(id.substring(5));
                if (idx >= 0 && idx < claimOptions.size()) onClaimChosen(claimOptions.get(idx));
            } else if (id.equals("claimCancel")) {
                overlay = OV_NONE;
                pendingClaimCard = null;
            } else if (id.startsWith("swap")) {
                int target = Integer.parseInt(id.substring(4));
                overlay = OV_NONE;
                swapHands(0, target);
                message = "Trocaste de mão com " + players.get(target).name + "! 🔀";
                finishEffect(0, GameEngine.nextIndex(0, direction, 1, players.size()));
            } else if (id.startsWith("wcpick")) {
                int idx = Integer.parseInt(id.substring(6));
                if (idx >= 0 && idx < players.get(0).hand.size()) {
                    humanPicksFaceDown(players.get(0).hand.get(idx));
                }
            } else if (id.startsWith("wcchal")) {
                int target = Integer.parseInt(id.substring(6));
                resolveWildOne(target);
            } else if (id.equals("wcstop")) {
                overlay = OV_NONE;
                finishWildChallenge();
            } else if (id.equals("drawPlay")) {
                overlay = OV_NONE;
                Card c = drawnCard;
                drawnCard = null;
                if (c != null) humanPlay(c);
            } else if (id.equals("drawPass")) {
                overlay = OV_NONE;
                drawnCard = null;
                players.get(0).recentlyDrew = true;
                message = "Guardaste a carta comprada e passas a vez.";
                currentPlayer = GameEngine.nextIndex(0, direction, 1, players.size());
                scheduleDelayed(new Runnable() {
                    @Override public void run() { scheduleTurn(); }
                }, 800);
            }
            invalidate();
        }

        private void onColorChosen(Card.Color color) {
            overlay = OV_NONE;
            if (pendingClaim != null && pendingClaimCard != null) {
                Card card = pendingClaimCard;
                GameEngine.Claim claim = pendingClaim;
                pendingClaimCard = null;
                pendingClaim = null;
                executePlay(0, card, claim, color);
                return;
            }
            Card card = pendingWildCard;
            pendingWildCard = null;
            if (card != null) executePlay(0, card, GameEngine.claimOf(card), color);
        }

        private void onUnoButton() {
            if (humanUnoPending) {
                humanUnoPending = false;
                players.get(0).saidUno = true;
                message = "UM! 🎉 Disseste a tempo.";
                soundPlay();
                Runnable cont = pendingContinuation;
                pendingContinuation = null;
                if (cont != null) scheduleDelayed(cont, 500);
                invalidate();
                return;
            }
            if (currentPlayer == 0 && players.get(0).hand.size() == 2) {
                preCalledUno = true;
                message = "UM! preparado — joga a penúltima carta. 🎉";
                soundPlay();
                invalidate();
            }
        }

        private void onCatchButton() {
            if (unoCatchBot < 0) return;
            int bot = unoCatchBot;
            unoCatchBot = -1;
            drawCards(bot, 2, true);
            message = "Apanhaste " + players.get(bot).name
                    + " sem dizer UM!: compra 2 cartas. 😄";
            soundAction();
            Runnable cont = pendingContinuation;
            pendingContinuation = null;
            if (cont != null) scheduleDelayed(cont, 900);
            invalidate();
        }
    }
}
