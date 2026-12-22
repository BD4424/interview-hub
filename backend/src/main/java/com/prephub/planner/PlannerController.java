package com.prephub.planner;

import com.prephub.planner.PlannerDtos.CarryRequest;
import com.prephub.planner.PlannerDtos.CopyRequest;
import com.prephub.planner.PlannerDtos.DayView;
import com.prephub.planner.PlannerDtos.Insights;
import com.prephub.planner.PlannerDtos.LibraryItem;
import com.prephub.planner.PlannerDtos.Settings;
import com.prephub.planner.PlannerDtos.StatusRequest;
import com.prephub.planner.PlannerDtos.Task;
import com.prephub.planner.PlannerDtos.TaskRequest;
import com.prephub.planner.PlannerDtos.Template;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/planner")
public class PlannerController {

    private final PlannerService service;

    public PlannerController(PlannerService service) { this.service = service; }

    @GetMapping("/day")
    public DayView day(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.day(date == null ? service.today() : date);
    }

    @PostMapping("/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    public Task create(@RequestBody TaskRequest r) { return service.create(r); }

    @PutMapping("/tasks/{id}")
    public Task update(@PathVariable long id, @RequestBody TaskRequest r) { return service.update(id, r); }

    @PatchMapping("/tasks/{id}/status")
    public Task status(@PathVariable long id, @RequestBody StatusRequest r) { return service.setStatus(id, r); }

    @DeleteMapping("/tasks/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) { service.delete(id); }

    @PostMapping("/tasks/{id}/copy")
    public Task copy(@PathVariable long id, @RequestBody(required = false) CopyRequest r) {
        return service.copy(id, r == null ? null : r.taskDate());
    }

    /** body: { "ids": [1,2], "toDate": "2026-10-15" } */
    @PostMapping("/tasks/carry")
    public List<Task> carry(@RequestBody Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        List<Number> ids = (List<Number>) body.getOrDefault("ids", List.of());
        Object to = body.get("toDate");
        return service.carryOver(ids.stream().map(Number::longValue).toList(), to == null ? null : LocalDate.parse(to.toString()));
    }

    @PostMapping("/carry-day")
    public List<Task> carryDay(@RequestBody CarryRequest r) { return service.carryDay(r.fromDate(), r.toDate()); }

    @GetMapping("/library")
    public List<LibraryItem> library(@RequestParam(required = false) String q) { return service.library(q); }

    @GetMapping("/templates")
    public List<Template> templates() { return service.templates(); }

    @PostMapping("/templates")
    public Template saveTemplate(@RequestBody Template t) { return service.saveTemplate(t); }

    @DeleteMapping("/templates/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteTemplate(@PathVariable long id) { service.deleteTemplate(id); }

    @GetMapping("/insights")
    public Insights insights() { return service.insights(); }

    @GetMapping("/settings")
    public Settings settings() { return service.settings(); }

    @PutMapping("/settings")
    public Settings updateSettings(@RequestBody Settings s) { return service.updateSettings(s); }
}
