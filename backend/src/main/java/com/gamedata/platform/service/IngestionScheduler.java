package com.gamedata.platform.service;

import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class IngestionScheduler {

    private final SteamAppDetailsIngestionService steamAppDetailsIngestionService;
    private final SteamTopGamesIngestionService steamTopGamesIngestionService;
    private final boolean enabled;
    private final boolean steamChartsEnabled;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean steamChartsRunning = new AtomicBoolean(false);

    public IngestionScheduler(
            SteamAppDetailsIngestionService steamAppDetailsIngestionService,
            SteamTopGamesIngestionService steamTopGamesIngestionService,
            @Value("${platform.ingestion.scheduler-enabled:false}") boolean enabled,
            @Value("${platform.ingestion.steam-charts-scheduler-enabled:false}") boolean steamChartsEnabled) {
        this.steamAppDetailsIngestionService = steamAppDetailsIngestionService;
        this.steamTopGamesIngestionService = steamTopGamesIngestionService;
        this.enabled = enabled;
        this.steamChartsEnabled = steamChartsEnabled;
    }

    @Scheduled(
            initialDelayString = "${platform.ingestion.scheduler-initial-delay-ms:60000}",
            fixedDelayString = "${platform.ingestion.scheduler-fixed-delay-ms:3600000}")
    public void runPendingCandidates() {
        if (!enabled || !running.compareAndSet(false, true)) {
            return;
        }

        try {
            steamAppDetailsIngestionService.runPendingCandidates();
        } finally {
            running.set(false);
        }
    }

    @Scheduled(
            initialDelayString = "${platform.ingestion.steam-charts-scheduler-initial-delay-ms:30000}",
            fixedDelayString = "${platform.ingestion.steam-charts-scheduler-fixed-delay-ms:3600000}")
    public void collectSteamTopGames() {
        if (!steamChartsEnabled || !steamChartsRunning.compareAndSet(false, true)) {
            return;
        }

        try {
            steamTopGamesIngestionService.collectTopConcurrentGames();
        } finally {
            steamChartsRunning.set(false);
        }
    }
}
