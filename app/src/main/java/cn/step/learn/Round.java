package cn.step.learn;

import java.util.*;
import java.util.regex.Pattern;

/** UI-independent rules. A wrong answer goes to the back of the queue. */
final class Round {
    static final int MEANING = 0, CLOZE = 1, MIXED = 2;

    static final class Card {
        private static final Pattern SEPARATORS=Pattern.compile("[、，；;]");
        final String topic, term, meaning, example, translation;
        final String pos, context, contextZh, excludeGroup, ipa, forms;
        private final String[] senses;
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
            this(topic,term,meaning,example,translation,pos,context,contextZh,excludeGroup,ipa,"");
        }
        Card(String topic, String term, String meaning, String example, String translation,
             String pos, String context, String contextZh, String excludeGroup, String ipa, String forms) {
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
            this.forms = forms;
            this.senses = SEPARATORS.split(meaning);
        }
        boolean dialogue() { return english() && ("chat".equals(topic) || "help".equals(topic)
                || "team".equals(topic) || "feel".equals(topic)); }
        boolean english() { return !pos.isEmpty(); }
        String key() { return topic + ":" + term; }
        boolean conflicts(Card other) {
            if (!topic.equals(other.topic) || term.equalsIgnoreCase(other.term)
                    || (!example.isEmpty() && example.equals(other.example))
                    || (!excludeGroup.isEmpty() && excludeGroup.equals(other.excludeGroup))) return true;
            for (String a:senses) for (String b:other.senses)
                if (a.equals(b)) return true;
            return false;
        }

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
            if (!card.english() || (!card.example.isEmpty() && card.termAt()<0)) continue;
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
        // Draw a few random alternatives instead of shuffling thousands of definitions.
        // A complete pass still finds all available matches for rare parts of speech.
        List<String> set = new ArrayList<>(4);
        for (int pass=0;pass<2 && set.size()<3 && !bank.isEmpty();pass++) {
            int start=random.nextInt(bank.size());
            for (int i=-32;i<bank.size() && set.size()<3;i++) {
                Card card=bank.get(i<0?random.nextInt(bank.size()):(start+i)%bank.size());
                if ((pass==0 && !question.pos.equals(card.pos)) || question.conflicts(card)) continue;
                String option=fill ? card.term : card.meaning;
                if (!set.contains(option)) set.add(option);
            }
        }
        set.add(solution());
        Collections.shuffle(set, random);
        options = Collections.unmodifiableList(set);
    }
}
