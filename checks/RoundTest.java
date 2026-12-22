package cn.step.learn;

import cn.step.learn.Round.Card;
import java.util.*;
import static cn.step.learn.Round.Phase.*;

/** Exercises the same state machine used by the lock screen, without Android. */
public final class RoundTest {
    private static int rounds, answers, misses;

    // Include duplicate definitions and four topics like the review deck.
    private static List<Card> bank() {
        List<Card> cards = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            for (String topic : List.of("daily", "travel", "work", "idiom")) {
                cards.add(new Card(topic, topic + i, topic + " meaning " + (i % 8), "", ""));
            }
        }
        return List.copyOf(cards);
    }

    private static void study(Round round, List<Card> cards) {
        round.previous();
        for (int i = 0; i < cards.size(); i++) {
            assert round.phase() == STUDY && round.studiedIndex() == i;
            assert round.current() == cards.get(i);
            round.submit(round.current().meaning);
            assert round.phase() == STUDY && round.answer() == null;
            if (i > 0) {
                round.previous();
                assert round.current() == cards.get(i - 1);
                round.advance();
                assert round.current() == cards.get(i);
            }
            round.advance();
        }
        assert round.phase() == TEST && round.passed() == 0;
    }

    private static void answer(Round round, List<Card> bank, boolean right, int passed,
                               Set<String> missed) {
        Card card = round.current();
        List<String> options = round.options();
        assert round.phase() == TEST && round.answer() == null;
        Set<String> valid = new HashSet<>();
        for (Card other : bank) {
            if (other.topic.equals(card.topic)) valid.add(other.meaning);
        }
        assert options.size() == Math.min(4, valid.size());
        assert new HashSet<>(options).size() == options.size();
        assert valid.containsAll(options) && options.contains(card.meaning);

        // Back, repeated continue, and an invalid choice must never skip a question.
        round.previous();
        round.advance();
        round.submit("not an option");
        assert round.phase() == TEST && round.current() == card && round.answer() == null;
        assert round.passed() == passed && round.options().equals(options);

        String wrong = options.stream().filter(o -> !o.equals(card.meaning)).findFirst().orElseThrow();
        String first = right ? card.meaning : wrong;
        round.submit(first);
        round.submit(first);
        round.submit(right ? wrong : card.meaning);
        round.previous();
        assert round.phase() == FEEDBACK && round.current() == card;
        assert round.correct() == right && first.equals(round.answer());
        assert round.passed() == passed;
        if (!right) {
            missed.add(card.term);
            misses++;
        }
        assert round.missed.equals(missed);
        round.advance();
        round.advance();
        assert round.passed() == passed + (right ? 1 : 0);
        assert round.answer() == null;
        answers++;
    }

    private static void run(List<Card> bank, List<Card> cards, int seed, int maxMisses) {
        Round round = new Round(bank, cards, new Random(seed));
        study(round, cards);
        Set<String> missed = new HashSet<>();
        Set<Card> unseen = new HashSet<>(cards);
        Deque<Card> retries = new ArrayDeque<>();
        int passed = 0;
        int step = 0;
        for (int pass = 0; pass <= maxMisses; pass++) {
            // First pass has random order. Every later pass must follow FIFO order.
            int n = pass == 0 ? cards.size() : retries.size();
            for (int i = 0; i < n; i++) {
                Card current = round.current();
                assert round.phase() == TEST;
                if (pass == 0) {
                    assert unseen.remove(current) : "Skipped or repeated a new question";
                } else {
                    assert current == retries.removeFirst() : "Wrong retry order";
                }
                boolean right = pass == maxMisses ||
                    (cards.size() > 1 && (step + seed) % 3 == 0);
                answer(round, bank, right, passed, missed);
                if (right) passed++;
                else retries.addLast(current);
                assert (round.phase() == COMPLETE) == (passed == cards.size());
                step++;
            }
        }
        assert unseen.isEmpty() && retries.isEmpty();
        assert passed == cards.size() && round.phase() == COMPLETE;
        round.submit(cards.get(0).meaning);
        round.previous();
        round.advance();
        assert round.phase() == COMPLETE && round.passed() == cards.size();
        assert round.missed.equals(missed) && round.current() == null;
        rounds++;
    }

    public static void main(String[] args) {
        List<Card> bank = bank();
        try {
            new Round(bank, List.of(), new Random(0));
            throw new AssertionError("Empty deck must not grant access");
        } catch (IllegalArgumentException expected) {
            // An empty review selection cannot start a round.
        }

        List<Card> daily = bank.stream().filter(c -> c.topic.equals("daily")).toList();
        run(daily.subList(0, 2), daily.subList(0, 1), 0, 20);
        for (int seed = 0; seed < 100; seed++) {
            try {
                run(bank, daily.subList(0, 3), seed, 0);
                run(bank, daily.subList(0, 5), seed, 2);
                run(bank, bank.subList(0, 10), seed, 4);
                run(bank, bank.subList(0, 1), seed, 3);
            } catch (AssertionError failure) {
                throw new AssertionError("seed=" + seed, failure);
            }
        }
        System.out.printf("PASS: %d rounds, %d answers, %d wrong answers retried%n",
            rounds, answers, misses);
    }
}
