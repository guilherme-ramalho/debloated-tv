package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Map;

public class HomeLooksTest {
    @Test
    public void everyLookIsASetOfExistingSwitches() {
        for (String look : HomeLooks.NAMES) assertFalse(look, HomeLooks.preset(look).isEmpty());
        assertEquals(Boolean.TRUE, HomeLooks.preset(HomeLooks.CINEMA).get("cinematic_home"));
    }

    @Test
    public void onlyCinemaKeepsTheCinematicShelf() {
        for (String look : HomeLooks.NAMES) {
            Map<String, Object> m = HomeLooks.preset(look);
            assertEquals(look, HomeLooks.CINEMA.equals(look), m.get("cinematic_home"));
        }
    }

    @Test
    public void savedKeysCoverEveryLook() {
        for (String look : HomeLooks.NAMES) assertTrue(HomeLooks.keys().containsAll(HomeLooks.preset(look).keySet()));
    }

    @Test
    public void aWholeScreenLookGoesAwayWithTheNextLook() {
        // apply() puts every saved key back before the next look, and a key the theme lacked is removed: home_scene
        // is one of them, so a grid look after Orbit leaves no home_scene behind.
        assertTrue(HomeLooks.keys().contains("home_scene"));
        for (String look : new String[]{HomeLooks.CINEMA, HomeLooks.CALM, HomeLooks.GLASS, HomeLooks.GALLERY}) {
            assertFalse(look, HomeLooks.preset(look).containsKey("home_scene"));
        }
    }

    @Test
    public void everyWholeScreenLookIsOneHomeKnows() {
        for (String look : new String[]{HomeLooks.ORBIT, HomeLooks.BIG_TYPE, HomeLooks.CORKBOARD, HomeLooks.NOIR}) {
            assertTrue(look, SceneHost.known(look));
            assertEquals(look, HomeLooks.preset(look).get("home_scene"));
        }
        assertFalse(SceneHost.known("neon"));
        assertFalse(SceneHost.known(""));
    }

    @Test(expected = IllegalArgumentException.class)
    public void anUnknownLookIsRefused() {
        HomeLooks.preset("neon");
    }
}
