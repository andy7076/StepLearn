package cn.step.learn;

import cn.step.learn.Round.Card;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static cn.step.learn.Round.Phase.*;

/** Feed the actual packaged lessons to the Android-independent quiz engine. */
public final class VocabularyTest {
    private static Card read(String line) {
        String[] f = line.split("\t", -1);
        assert f.length == 10 : line;
        Card c = new Card(f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7], f[8], f[9]);
        assert c.english() == !c.ipa.isBlank() : c.term;
        assert c.dialogue() == Set.of("chat", "help", "team", "feel").contains(c.topic) : c.term;
        assert c.english() && !c.ipa.isBlank() && c.example.isEmpty()==c.translation.isEmpty() : c.term;
        assert c.context.isEmpty()==c.contextZh.isEmpty();
        if (c.dialogue()) assert !c.context.isEmpty();
        if (c.example.isEmpty()) {
            assert !c.dialogue() && c.blank().isEmpty() && c.termAt()==-1 : c.term;
            return c;
        }
        Pattern term = Pattern.compile("(?iu)(?<!\\p{L})" + Pattern.quote(c.term) + "(?!\\p{L})");
        Matcher match = term.matcher(c.example);
        assert match.find() && c.termAt() == match.start() : c.term;
        assert c.blank().equals(match.replaceFirst("____")) : c.term;
        assert !term.matcher(c.blank()).find() : c.term;
        return c;
    }

    private static void answer(Round round, List<Card> bank, boolean right) {
        Card c = round.current();
        boolean cloze = round.cloze();
        String key = cloze ? c.term : c.meaning;
        List<String> options = round.options();
        assert round.phase() == TEST && round.answer() == null : c.term;
        assert round.solution().equals(key) : c.term;
        assert options.size() == 4 && new HashSet<>(options).size() == 4 : c.term;
        assert Collections.frequency(options, key) == 1 : c.term;

        Set<String> allowed = new HashSet<>(), preferred = new HashSet<>();
        for (Card other : bank) {
            if (other == c || !other.topic.equals(c.topic)) continue;
            if (!c.example.isEmpty() && other.example.equals(c.example)) continue;
            if (c.conflicts(other)) continue;
            if (!c.excludeGroup.isEmpty() && c.excludeGroup.equals(other.excludeGroup)) continue;
            String option = cloze ? other.term : other.meaning;
            allowed.add(option);
            if (other.pos.equals(c.pos)) preferred.add(option);
        }
        List<String> wrong = options.stream().filter(o -> !o.equals(key)).toList();
        assert allowed.containsAll(wrong) : c.term + " invalid distractors: " + wrong;
        assert wrong.stream().filter(preferred::contains).count() == Math.min(3, preferred.size()) : c.term;

        int before = round.passed();
        round.submit(right ? key : wrong.get(0));
        assert round.phase() == FEEDBACK && round.current() == c && round.correct() == right : c.term;
        assert round.cloze() == cloze && round.solution().equals(key) : c.term;
        round.advance();
        assert round.passed() == before + (right ? 1 : 0) : c.term;
    }

    // Simulate a cross-topic review. Miss every card once, then clear the retry queue.
    private static void review(List<Card> bank, int mode) {
        Round round = new Round(bank, bank, new Random(137 + mode), 0, mode);
        for (Card c : bank) {
            assert round.phase() == STUDY && round.current() == c : c.term;
            round.advance();
        }
        Map<Card, Boolean> retry = new LinkedHashMap<>();
        Boolean lastEnglish = null;
        for (int i = 0; i < bank.size(); i++) {
            Card c = round.current();
            boolean blank = round.cloze();
            if (!c.english() || mode == Round.MEANING) {
                assert !blank : c.term;
            } else if (mode == Round.CLOZE) {
                assert blank : c.term;
            } else {
                assert lastEnglish == null || lastEnglish != blank : "Mixed mode repeated at " + c.term;
                lastEnglish = blank;
            }
            assert !retry.containsKey(c) : c.term;
            retry.put(c, blank);
            answer(round, bank, false);
            assert round.passed() == 0 && round.missed.contains(c.key()) : c.term;
        }
        for (Map.Entry<Card, Boolean> item : retry.entrySet()) {
            assert round.current() == item.getKey() : "Retry order changed at " + item.getKey().term;
            assert round.cloze() == item.getValue() : "Retry mode changed at " + item.getKey().term;
            answer(round, bank, true);
        }
        assert round.phase() == COMPLETE && round.passed() == bank.size();
        assert round.missed.size() == bank.size();
    }

    // Make each conflict deterministic instead of hoping a random draw exposes it.
    private static void checkExclusions(List<Card> bank) {
        int grouped = 0;
        for (Card c : bank) {
            if (c.excludeGroup.isEmpty()) continue;
            List<Card> group = bank.stream().filter(o -> c.topic.equals(o.topic)
                    && c.excludeGroup.equals(o.excludeGroup)).toList();
            assert group.size() > 1 : "Unpaired exclusion: " + c.term;
            for (int mode : List.of(Round.MEANING, Round.CLOZE)) {
                Round round = new Round(group, List.of(c), new Random(0), 0, mode);
                round.advance();
                assert round.options().equals(List.of(round.solution())) : c.term + " " + round.options();
            }
            grouped++;
        }
        assert grouped > 0 : "No exclusion groups loaded from the asset";
        System.out.printf("PASS: %d cards with mutually exclusive answers%n", grouped);
    }

    public static void main(String[] args) throws IOException {
        List<Card> bank = Files.readAllLines(Path.of(args[0])).stream().map(VocabularyTest::read).toList();
        assert bank.size() == 36556;
        checkExclusions(bank);
        // Exercise every card across topics without building a set of 8,000 valid
        // distractors on every attempt. Retain enough same-topic alternatives.
        Map<String,List<Card>> topics=new LinkedHashMap<>();
        for (Card card:bank) topics.computeIfAbsent(card.topic,t->new ArrayList<>()).add(card);
        for (int mode : List.of(Round.MEANING, Round.CLOZE, Round.MIXED)) {
            List<Card> combined=new ArrayList<>();
            for (List<Card> rows:topics.values()) {
                int groups=Math.max(1,rows.size()/120);
                for (int i=0;i<groups;i++) {
                    List<Card> batch=rows.subList(i*rows.size()/groups,(i+1)*rows.size()/groups);
                    if (i==0) combined.addAll(batch);
                    else review(batch,mode);
                }
            }
            review(combined,mode);
        }
        Card a=new Card("cet4","able","能够、能干的","","","adj.","","");
        Card b=new Card("cet4","capable","有能力的、能干的","","","adj.","","");
        assert a.conflicts(b) && b.conflicts(a);
        assert !a.conflicts(new Card("cet4","fast","快的","","","adj.","",""));
        System.out.printf("PASS: 3 quiz modes, %d first attempts and %d retries%n", bank.size()*3, bank.size()*3);
    }
}
