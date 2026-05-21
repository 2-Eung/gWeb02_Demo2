package com.gamedata.platform.api;

import java.util.List;

import com.gamedata.platform.service.DemoDataService;
import com.gamedata.platform.service.DemoDataService.GameDetail;
import com.gamedata.platform.service.DemoDataService.GameRelations;
import com.gamedata.platform.service.DemoDataService.GameSummary;
import com.gamedata.platform.service.DemoDataService.MetricPoint;
import com.gamedata.platform.service.DemoDataService.RagDocumentSummary;
import com.gamedata.platform.service.DemoDataService.SteamTopGamesResponse;
import com.gamedata.platform.service.DemoDataService.TrendResponse;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@CrossOrigin
@RestController
@RequestMapping("/api")
public class GameController {

    private final DemoDataService demoDataService;

    public GameController(DemoDataService demoDataService) {
        this.demoDataService = demoDataService;
    }

    @GetMapping("/games")
    public List<GameSummary> games(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String tag,
            @RequestParam(required = false) String genre,
            @RequestParam(required = false) String platform,
            @RequestParam(required = false) Boolean free,
            @RequestParam(required = false) Boolean discounted,
            @RequestParam(required = false) Double minSatisfaction,
            @RequestParam(required = false) String engine,
            @RequestParam(required = false) String company) {
        return demoDataService.findGames(q, tag, genre, platform, free, discounted, minSatisfaction, engine, company);
    }

    @GetMapping("/games/{id}")
    public ResponseEntity<GameDetail> game(@PathVariable long id) {
        return demoDataService.findGame(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/games/{id}/metrics")
    public List<MetricPoint> metrics(@PathVariable long id) {
        return demoDataService.metrics(id);
    }

    @GetMapping("/games/{id}/relations")
    public GameRelations relations(@PathVariable long id) {
        return demoDataService.relations(id);
    }

    @GetMapping("/games/{id}/recommendations")
    public List<GameSummary> recommendations(@PathVariable long id) {
        return demoDataService.recommendations(id);
    }

    @GetMapping("/games/{id}/rag-documents")
    public List<RagDocumentSummary> ragDocuments(@PathVariable long id) {
        return demoDataService.ragDocuments(id);
    }

    @GetMapping("/trends")
    public TrendResponse trends() {
        return demoDataService.trends();
    }

    @GetMapping("/rankings/popular")
    public List<GameSummary> popular() {
        return demoDataService.popularRanking();
    }

    @GetMapping("/rankings/satisfaction")
    public List<GameSummary> satisfaction() {
        return demoDataService.satisfactionRanking();
    }

    @GetMapping("/rankings/steam-top-games")
    public SteamTopGamesResponse steamTopGames() {
        return demoDataService.steamTopGames();
    }
}
