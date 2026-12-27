package com.atlasmind.atlaswatch.service;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The words of one film's description and keywords, as numbers. Comparing thousands of
 * films word by word as text took most of the time of a signed-in Pick for Me list.
 *
 * @param ids    each different word once
 * @param counts how often the word at the same position appears
 * @param total  all words, repeats included
 */
record PlotWords(int[] ids, int[] counts, int total) {

    /** Gives every word a number. Only words numbered by the same vocabulary can be compared. */
    static class Vocabulary {
        private final Map<String, Integer> idByWord = new ConcurrentHashMap<>();
        private final AtomicInteger nextId = new AtomicInteger();

        PlotWords encode(List<String> words) {
            Map<Integer, Integer> countById = new TreeMap<>();
            for (String word : words) {
                countById.merge(idByWord.computeIfAbsent(word, unseen -> nextId.getAndIncrement()), 1, Integer::sum);
            }
            return new PlotWords(
                    countById.keySet().stream().mapToInt(Integer::intValue).toArray(),
                    countById.values().stream().mapToInt(Integer::intValue).toArray(),
                    words.size());
        }

        int size() {
            return nextId.get();
        }
    }
}
