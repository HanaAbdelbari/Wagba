package com.wagba.restaurants.quote;

import java.util.List;

public class QuoteRejectedException extends RuntimeException {

    private final List<QuoteProblem> problems;

    public QuoteRejectedException(List<QuoteProblem> problems) {
        super("Quote rejected: " + problems.size() + " problem(s)");
        this.problems = List.copyOf(problems);
    }

    public List<QuoteProblem> getProblems() {
        return problems;
    }
}