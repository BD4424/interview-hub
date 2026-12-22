package com.prephub.history;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/history")
public class ActivityHistoryController {

    private final ActivityHistoryService service;

    public ActivityHistoryController(ActivityHistoryService service) { this.service = service; }

    /** type = ALL | MOCK_TEST | INTERVIEW */
    @GetMapping("/recent")
    public List<ActivityHistoryService.ActivityItem> recent(@RequestParam(defaultValue = "10") int limit,
                                                           @RequestParam(defaultValue = "ALL") String type) {
        return service.recent(limit, type);
    }
}
