package org.androshogi.ui.main;

import org.androshogi.engine.AnalysisController;
import org.androshogi.engine.EngineSession;

final class SearchAdapter {
    static AnalysisController.Searcher create(EngineSession session, int multiPv) {
        return new AnalysisController.Searcher() {
            @Override
            public boolean start(String sfen, int timeMs, EngineSession.SearchCallback callback) {
                // Returning from Settings may have queued the manual value. Pin each
                // position to this run's choice before EngineSession sends its options.
                session.setOption("MultiPV", String.valueOf(multiPv));
                return session.startSearch(sfen, timeMs, callback);
            }

            @Override
            public boolean isSearching() {
                return session.isSearching();
            }

            @Override
            public boolean isAvailable() {
                return session.getState() != EngineSession.State.CLOSED;
            }

            @Override
            public void stop() {
                session.stopSearch();
            }
        };
    }
}
