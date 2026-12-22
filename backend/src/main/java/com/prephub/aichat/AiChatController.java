package com.prephub.aichat;

import com.prephub.aichat.AiChatService.Conversation;
import com.prephub.aichat.AiChatService.ConversationDetail;
import com.prephub.aichat.AiChatService.SendRequest;
import com.prephub.aichat.AiChatService.SendResult;
import com.prephub.aichat.AiChatService.StartRequest;
import com.prephub.aichat.AiChatService.Status;
import com.prephub.aichat.AiChatService.Topic;
import com.prephub.aichat.AiChatService.UpdateRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/ai-chat")
public class AiChatController {

    private final AiChatService service;

    public AiChatController(AiChatService service) { this.service = service; }

    @GetMapping("/status")
    public Status status() { return service.status(); }

    @GetMapping("/topics")
    public List<Topic> topics() { return service.topics(); }

    @GetMapping("/conversations")
    public List<Conversation> conversations(@RequestParam(required = false) Long topicId,
                                            @RequestParam(required = false) String topicName) {
        return service.conversations(topicId, topicName);
    }

    @PostMapping("/conversations")
    @ResponseStatus(HttpStatus.CREATED)
    public Conversation start(@RequestBody StartRequest r) { return service.start(r); }

    @GetMapping("/conversations/{id}")
    public ConversationDetail detail(@PathVariable long id) { return service.detail(id); }

    @PatchMapping("/conversations/{id}")
    public Conversation update(@PathVariable long id, @RequestBody UpdateRequest r) { return service.update(id, r); }

    @DeleteMapping("/conversations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) { service.delete(id); }

    @PostMapping("/conversations/{id}/messages")
    public SendResult send(@PathVariable long id, @RequestBody SendRequest r) { return service.send(id, r); }
}
