# Keep Spatial SDK & reflection-registered ECS systems intact
-keep class com.pico.crimescenecleaner.ecs.CrimeSceneGameSystem { *; }
-keep class com.pico.spatial.** { *; }
-keepattributes SourceFile,LineNumberTable
