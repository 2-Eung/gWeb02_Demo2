package com.gamedata.platform.api;

import java.util.List;

import com.gamedata.platform.service.DemoDataService;
import com.gamedata.platform.service.DemoDataService.AddCandidatesRequest;
import com.gamedata.platform.service.DemoDataService.AdminOperationResult;
import com.gamedata.platform.service.DemoDataService.ApiRequestLog;
import com.gamedata.platform.service.DemoDataService.ExternalGameIdMatch;
import com.gamedata.platform.service.DemoDataService.IngestionCandidate;
import com.gamedata.platform.service.DemoDataService.IngestionRun;
import com.gamedata.platform.service.DemoDataService.ManualMatchRequest;
import com.gamedata.platform.service.DemoDataService.RagPipelineStatus;

import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.ResponseEntity;

@CrossOrigin
@RestController
@RequestMapping("/api/admin/ingestion")
public class IngestionAdminController {

    private final DemoDataService demoDataService;

    public IngestionAdminController(DemoDataService demoDataService) {
        this.demoDataService = demoDataService;
    }

    @PostMapping("/candidates")
    public List<IngestionCandidate> addCandidates(@RequestBody AddCandidatesRequest request) {
        return demoDataService.addCandidates(request);
    }

    @PostMapping("/run")
    public IngestionRun run() {
        return demoDataService.runIngestion();
    }

    @PostMapping("/steam-top-games/collect")
    public AdminOperationResult collectSteamTopGames() {
        return demoDataService.collectSteamTopGames();
    }

    @GetMapping("/runs")
    public List<IngestionRun> runs() {
        return demoDataService.runs();
    }

    @GetMapping("/candidates")
    public List<IngestionCandidate> candidates() {
        return demoDataService.candidates();
    }

    @PostMapping("/candidates/{id}/retry")
    public ResponseEntity<IngestionCandidate> retryCandidate(@PathVariable long id) {
        return demoDataService.retryCandidate(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/matches")
    public ResponseEntity<ExternalGameIdMatch> manualMatch(@RequestBody ManualMatchRequest request) {
        return demoDataService.manualMatch(request)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.badRequest().build());
    }

    @PostMapping("/games/{id}/metrics/recalculate")
    public ResponseEntity<AdminOperationResult> recalculateMetrics(@PathVariable long id) {
        AdminOperationResult result = demoDataService.recalculateMetrics(id);
        return result.success()
                ? ResponseEntity.ok(result)
                : ResponseEntity.notFound().build();
    }

    @PostMapping("/games/{id}/graph/sync")
    public ResponseEntity<AdminOperationResult> syncGraph(@PathVariable long id) {
        AdminOperationResult result = demoDataService.syncGraph(id);
        return result.success()
                ? ResponseEntity.ok(result)
                : ResponseEntity.notFound().build();
    }

    @GetMapping("/rag-status")
    public RagPipelineStatus ragStatus() {
        return demoDataService.ragPipelineStatus();
    }

    @GetMapping("/api-logs")
    public List<ApiRequestLog> apiLogs() {
        return demoDataService.apiRequestLogs();
    }
}
