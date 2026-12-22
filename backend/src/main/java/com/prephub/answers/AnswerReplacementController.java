package com.prephub.answers;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/questions/{questionId}")
public class AnswerReplacementController {

    private final AnswerReplacementService service;

    public AnswerReplacementController(AnswerReplacementService service) { this.service = service; }

    /** Replace the bank answer with an AI model answer (old answer is archived). */
    @PutMapping("/answer/model")
    public AnswerReplacementService.ReplaceResult replace(@PathVariable long questionId,
                                                          @RequestBody AnswerReplacementService.ReplaceRequest body) {
        return service.replaceWithModelAnswer(questionId, body);
    }

    @PostMapping("/answer/history/{historyId}/revert")
    public void revert(@PathVariable long questionId, @PathVariable long historyId) {
        service.revert(questionId, historyId);
    }

    @GetMapping("/answer/history")
    public List<AnswerReplacementService.HistoryEntry> history(@PathVariable long questionId) {
        return service.history(questionId);
    }
}
