package ink.windlively.dataflow.server.web.controller;

import ink.windlively.dataflow.core.FlowExecution.Outcome;
import ink.windlively.dataflow.monitor.ExecutionJournal;
import ink.windlively.dataflow.server.entity.HttpResult;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/monitor")
public class ExecutionController {
    private final ExecutionJournal journal;

    public ExecutionController(ExecutionJournal journal) {
        this.journal = journal;
    }

    @GetMapping("/overview")
    public HttpResult<ExecutionJournal.Overview> overview(@RequestParam(defaultValue = "60") int seconds) {
        return HttpResult.SUCCESS(journal.overview(seconds));
    }

    @GetMapping("/executions")
    public HttpResult<ExecutionJournal.Results> executions(@RequestParam(defaultValue = "") String q,
                                                          @RequestParam(defaultValue = "") String flow,
                                                          @RequestParam(required = false) Outcome outcome,
                                                          @RequestParam(defaultValue = "50") int limit) {
        return HttpResult.SUCCESS(journal.search(q, flow, outcome, limit));
    }
}
