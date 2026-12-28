package com.prephub.planner;

import com.prephub.planner.PlannerDtos.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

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

    /** Set repeatDays (e.g. ["MON","WED","FRI"]) to create a repeating task instead of a one-off. */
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

    /** Make an existing one-off task repeat on the given days. */
    @PostMapping("/tasks/{id}/repeat")
    public Task repeat(@PathVariable long id, @RequestBody RepeatRequest r) { return service.makeRepeating(id, r); }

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

    @GetMapping("/recurrences")
    public List<Recurrence> recurrences() { return service.recurrences(); }

    @PutMapping("/recurrences/{id}")
    public Recurrence updateRecurrence(@PathVariable long id, @RequestBody RecurrenceRequest r) {
        return service.updateRecurrence(id, r);
    }

    /** Stops repeating after today; past occurrences are kept. */
    @DeleteMapping("/recurrences/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void stopRecurrence(@PathVariable long id) { service.stopRecurrence(id); }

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
