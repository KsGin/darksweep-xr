package com.pico.crimescenecleaner

import com.pico.crimescenecleaner.ui.CrimeSceneStage
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultStage
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultStage {
            PicoTheme {
                CrimeSceneStage()
            }
        }
    }
