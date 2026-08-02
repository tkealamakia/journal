package com.journal.web.ui;

import com.journal.config.JournalProperties;
import com.journal.model.SearchResult;
import com.journal.repository.SearchService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;

@Controller
public class SearchUiController {

    private static final String SESSION_KEY = "lastSearchQuery";

    private final JournalProperties journalProperties;
    private final SearchService searchService;

    public SearchUiController(JournalProperties journalProperties, SearchService searchService) {
        this.journalProperties = journalProperties;
        this.searchService = searchService;
    }

    @GetMapping("/search")
    public String search(@RequestParam(required = false) String q, HttpSession session, Model model) {
        String query = q;
        if (query == null) {
            query = (String) session.getAttribute(SESSION_KEY);
        } else {
            session.setAttribute(SESSION_KEY, query);
        }

        model.addAttribute("query", query != null ? query : "");

        if (query != null && !query.isBlank()) {
            List<SearchResult> results;
            try {
                results = searchService.search(baseDir(), query);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            model.addAttribute("results", results);
        }

        return "search";
    }

    private Path baseDir() {
        return Path.of(journalProperties.baseDir());
    }
}
