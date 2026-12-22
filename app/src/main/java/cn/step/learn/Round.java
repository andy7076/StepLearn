package cn.step.learn;

import java.util.*;

/** UI-independent rules. A wrong answer goes to the back of the queue. */
final class Round {
    static final class Card {
        final String topic, term, meaning, example, translation;
        Card(String topic, String term, String meaning, String example, String translation) {
            this.topic = topic;
            this.term = term;
            this.meaning = meaning;
            this.example = example;
            this.translation = translation;
        }
    }

    enum Phase { STUDY, TEST, FEEDBACK, COMPLETE }
    final List<Card> cards;
    final Set<String> missed = new HashSet<>();
    private final List<Card> bank;
    private final Deque<Card> pending;
    private final Random random;
    final int startPosition;
    private int index;
    private Phase phase = Phase.STUDY;
    private List<String> options;
    private String answer;

    Round(List<Card> bank, List<Card> cards, Random random) {
        this(bank, cards, random, 0);
    }

    Round(List<Card> bank, List<Card> cards, Random random, int startPosition) {
        if (cards.isEmpty()) throw new IllegalArgumentException("No cards");
        this.startPosition = startPosition;
        this.bank = bank;
        this.cards = Collections.unmodifiableList(new ArrayList<>(cards));
        List<Card> order = new ArrayList<>(cards);
        this.random = random;
        Collections.shuffle(order, random);
        pending = new ArrayDeque<>(order);
    }

    Phase phase() { return phase; }
    int studiedIndex() { return index; }
    int passed() { return cards.size() - pending.size(); }
    Card current() { return phase == Phase.STUDY ? cards.get(index) : pending.peekFirst(); }
    List<String> options() { return options; }
    String answer() { return answer; }
    boolean correct() { return answer != null && answer.equals(current().meaning); }

    void previous() {
        if (phase == Phase.STUDY && index > 0) index--;
    }

    void submit(String choice) {
        if (phase != Phase.TEST || !options.contains(choice)) return;
        answer = choice;
        if (!correct()) missed.add(current().term);
        phase = Phase.FEEDBACK;
    }

    void advance() {
        if (phase == Phase.STUDY) {
            if (index + 1 < cards.size()) { index++; return; }
        } else if (phase == Phase.FEEDBACK) {
            boolean right = correct();
            Card last = pending.removeFirst();
            if (!right) pending.addLast(last);
        } else return;

        answer = null;
        if (pending.isEmpty()) { phase = Phase.COMPLETE; return; }
        phase = Phase.TEST;
        Card question = current();
        ArrayList<String> alternatives = new ArrayList<>();
        for (Card card : bank) {
            if (card.topic.equals(question.topic) && !card.meaning.equals(question.meaning)
                    && !alternatives.contains(card.meaning)) alternatives.add(card.meaning);
        }
        Collections.shuffle(alternatives, random);
        List<String> set = new ArrayList<>(alternatives.subList(0, Math.min(3, alternatives.size())));
        set.add(question.meaning);
        Collections.shuffle(set, random);
        options = Collections.unmodifiableList(set);
    }
}
