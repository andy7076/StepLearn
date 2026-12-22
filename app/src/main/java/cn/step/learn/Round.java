package cn.step.learn;

import java.util.*;

/** UI-independent rules. A wrong answer goes to the back of the queue. */
final class Round {
    static final int MEANING = 0, CLOZE = 1, MIXED = 2;

    static final class Card {
        final String topic, term, meaning, example, translation;
        final String pos, context, contextZh, excludeGroup, ipa;
        Card(String topic, String term, String meaning, String example, String translation) {
            this(topic,term,meaning,example,translation,"","","");
        }
        Card(String topic, String term, String meaning, String example, String translation,
             String pos, String context, String contextZh) {
            this(topic, term, meaning, example, translation, pos, context, contextZh, "");
        }
        Card(String topic, String term, String meaning, String example, String translation,
             String pos, String context, String contextZh, String excludeGroup) {
            this(topic,term,meaning,example,translation,pos,context,contextZh,excludeGroup,"");
        }
        Card(String topic, String term, String meaning, String example, String translation,
             String pos, String context, String contextZh, String excludeGroup, String ipa) {
            this.topic = topic;
            this.term = term;
            this.meaning = meaning;
            this.example = example;
            this.translation = translation;
            this.pos = pos;
            this.context = context;
            this.contextZh = contextZh;
            this.excludeGroup = excludeGroup;
            this.ipa = ipa;
        }
        boolean dialogue() { return english() && ("chat".equals(topic) || "help".equals(topic)
                || "team".equals(topic) || "feel".equals(topic)); }
        boolean english() { return !pos.isEmpty(); }
        String key() { return topic + ":" + term; }

        // Use a complete word or phrase, even if a substring occurs earlier in the sentence.
        int termAt() {
            if (!english() || term.isEmpty()) return -1;
            String sentence=example.toLowerCase(Locale.ROOT), needle=term.toLowerCase(Locale.ROOT);
            for (int i=sentence.indexOf(needle); i>=0; i=sentence.indexOf(needle,i+1)) {
                int end=i+needle.length();
                if ((i==0 || !Character.isLetter(sentence.charAt(i-1))) &&
                        (end==sentence.length() || !Character.isLetter(sentence.charAt(end)))) return i;
            }
            return -1;
        }
        String blank() {
            int i=termAt();
            return i<0 ? "" : example.substring(0,i)+"____"+example.substring(i+term.length());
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
    private final Set<Card> blanks = new HashSet<>();

    Round(List<Card> bank, List<Card> cards, Random random) {
        this(bank, cards, random, 0);
    }

    Round(List<Card> bank, List<Card> cards, Random random, int startPosition) {
        this(bank,cards,random,startPosition,MEANING);
    }

    Round(List<Card> bank, List<Card> cards, Random random, int startPosition, int mode) {
        if (cards.isEmpty()) throw new IllegalArgumentException("No cards");
        this.startPosition = startPosition;
        this.bank = bank;
        this.cards = Collections.unmodifiableList(new ArrayList<>(cards));
        List<Card> order = new ArrayList<>(cards);
        this.random = random;
        Collections.shuffle(order, random);
        pending = new ArrayDeque<>(order);
        // Keep a missed item's question type stable when it returns at the end.
        boolean fill = mode==MIXED && random.nextBoolean();
        for (Card card: order) {
            if (!card.english() || card.termAt()<0) continue;
            if (mode==CLOZE || (mode==MIXED && fill)) blanks.add(card);
            fill=!fill;
        }
    }

    Phase phase() { return phase; }
    int studiedIndex() { return index; }
    int passed() { return cards.size() - pending.size(); }
    Card current() { return phase == Phase.STUDY ? cards.get(index) : pending.peekFirst(); }
    List<String> options() { return options; }
    String answer() { return answer; }
    boolean cloze() { return blanks.contains(current()); }
    String solution() { return cloze() ? current().term : current().meaning; }
    boolean correct() { return answer != null && answer.equals(solution()); }

    void previous() {
        if (phase == Phase.STUDY && index > 0) index--;
    }

    void submit(String choice) {
        if (phase != Phase.TEST || !options.contains(choice)) return;
        answer = choice;
        if (!correct()) missed.add(current().key());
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
        boolean fill = cloze();
        Set<String> seen = new HashSet<>();
        List<String> preferred = new ArrayList<>(), others = new ArrayList<>();
        for (Card card : bank) {
            if (!card.topic.equals(question.topic) || card.meaning.equals(question.meaning)
                    || card.term.equalsIgnoreCase(question.term)) continue;
            // Several new words are learned from the same bilingual example.
            if (!question.example.isEmpty() && card.example.equals(question.example)) continue;
            // Some natural replies could both fit this cue. Never grade one against the other.
            if (!question.excludeGroup.isEmpty() && question.excludeGroup.equals(card.excludeGroup)) continue;
            String option = fill ? card.term : card.meaning;
            if (!seen.add(option)) continue;
            // Prefer options with the same part of speech so grammar alone isn't the answer.
            (question.pos.equals(card.pos) ? preferred : others).add(option);
        }
        Collections.shuffle(preferred,random);
        if (preferred.size()<3) {
            Collections.shuffle(others,random);
            preferred.addAll(others);
        }
        List<String> set = new ArrayList<>(preferred.subList(0,Math.min(3,preferred.size())));
        set.add(solution());
        Collections.shuffle(set, random);
        options = Collections.unmodifiableList(set);
    }
}
