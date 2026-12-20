package com.voxmotion.core.model

/**
 * Generates real, fully editable multi-track [DocumentaryProject] graphs for all 12
 * documentary categories. Templates never use static screenshots: every title, shape,
 * map route, evidence pin, chronology node, and animation preset is an editable clip.
 */
object DocumentaryTemplatesCatalog {

    val allTemplates: List<DocumentaryTemplate> = listOf(
        DocumentaryTemplate(
            id = "tpl_historical",
            title = "Empire Turning Point",
            subtitle = "Editorial opener, dated chapter card, map zoom & archive framing",
            category = TemplateCategory.HISTORICAL,
            durationMs = 24_000L,
            sceneCount = 4,
            tags = listOf("History", "Editorial", "Chapters"),
            previewColorStart = 0xFF6957E8,
            previewColorEnd = 0xFF4236A8
        ),
        DocumentaryTemplate(
            id = "tpl_mystery",
            title = "Unexplained Signal",
            subtitle = "Moody vignette reveal, dossier highlight bar & question hook",
            category = TemplateCategory.MYSTERY,
            durationMs = 20_000L,
            sceneCount = 3,
            tags = listOf("Mystery", "Hook", "Atmosphere"),
            previewColorStart = 0xFF37474F,
            previewColorEnd = 0xFF6957E8
        ),
        DocumentaryTemplate(
            id = "tpl_crime",
            title = "Case File Breakdown",
            subtitle = "Evidence board with red-string links, exhibit labels & timestamps",
            category = TemplateCategory.CRIME_INVESTIGATION,
            durationMs = 22_000L,
            sceneCount = 4,
            tags = listOf("Crime", "Evidence", "Red String"),
            previewColorStart = 0xFFC0392B,
            previewColorEnd = 0xFF4A1813
        ),
        DocumentaryTemplate(
            id = "tpl_geography",
            title = "Corridor of Nations",
            subtitle = "Animated Horn of Africa & Red Sea route with region highlight",
            category = TemplateCategory.GEOGRAPHY,
            durationMs = 20_000L,
            sceneCount = 3,
            tags = listOf("Map", "Geography", "Borders"),
            previewColorStart = 0xFF29A89B,
            previewColorEnd = 0xFF1A6962
        ),
        DocumentaryTemplate(
            id = "tpl_biography",
            title = "Life in Chapters",
            subtitle = "Lower-third profile, milestone chronology & quotation reveal",
            category = TemplateCategory.BIOGRAPHY,
            durationMs = 24_000L,
            sceneCount = 4,
            tags = listOf("Biography", "Quotes", "Timeline"),
            previewColorStart = 0xFFB06D2F,
            previewColorEnd = 0xFF5D3714
        ),
        DocumentaryTemplate(
            id = "tpl_science",
            title = "Data & Discovery",
            subtitle = "Animated statistic counters, clean callout bars & diagram layers",
            category = TemplateCategory.SCIENCE,
            durationMs = 18_000L,
            sceneCount = 3,
            tags = listOf("Science", "Stats", "Counters"),
            previewColorStart = 0xFF1976D2,
            previewColorEnd = 0xFF0D47A1
        ),
        DocumentaryTemplate(
            id = "tpl_military",
            title = "Strategic Campaign",
            subtitle = "Tactical arrow routes, date stamp & archive sepia framing",
            category = TemplateCategory.MILITARY_HISTORY,
            durationMs = 22_000L,
            sceneCount = 4,
            tags = listOf("Military", "Arrows", "Map"),
            previewColorStart = 0xFF5D6B4A,
            previewColorEnd = 0xFF2F3824
        ),
        DocumentaryTemplate(
            id = "tpl_political",
            title = "The Treaty Explained",
            subtitle = "Newspaper headline reveal, split-quote card & bilateral map",
            category = TemplateCategory.POLITICAL_HISTORY,
            durationMs = 22_000L,
            sceneCount = 4,
            tags = listOf("Politics", "Headlines", "Quotes"),
            previewColorStart = 0xFF5C4D7D,
            previewColorEnd = 0xFF2E2640
        ),
        DocumentaryTemplate(
            id = "tpl_aviation",
            title = "Flight Path Reconstruction",
            subtitle = "Moving airplane route, altitude stat counter & radar pin",
            category = TemplateCategory.AVIATION_HISTORY,
            durationMs = 20_000L,
            sceneCount = 3,
            tags = listOf("Aviation", "Flight", "Map"),
            previewColorStart = 0xFF00838F,
            previewColorEnd = 0xFF004D54
        ),
        DocumentaryTemplate(
            id = "tpl_timeline_explainer",
            title = "Century Chronology",
            subtitle = "Animated horizontal timeline with zooming camera & key dates",
            category = TemplateCategory.TIMELINE_EXPLAINER,
            durationMs = 20_000L,
            sceneCount = 4,
            tags = listOf("Timeline", "Dates", "Explainer"),
            previewColorStart = 0xFF6957E8,
            previewColorEnd = 0xFF29A89B
        ),
        DocumentaryTemplate(
            id = "tpl_map_explainer",
            title = "Atlas Route Explainer",
            subtitle = "Dual-location ship & plane paths with moving camera keyframes",
            category = TemplateCategory.MAP_EXPLAINER,
            durationMs = 18_000L,
            sceneCount = 3,
            tags = listOf("Map", "Routes", "Travel"),
            previewColorStart = 0xFF29A89B,
            previewColorEnd = 0xFF0E6C73
        ),
        DocumentaryTemplate(
            id = "tpl_evidence_inv",
            title = "Investigation Board",
            subtitle = "Full corkboard canvas with linked documents, dates & camera pan",
            category = TemplateCategory.EVIDENCE_INVESTIGATION,
            durationMs = 22_000L,
            sceneCount = 4,
            tags = listOf("Investigation", "Board", "Docs"),
            previewColorStart = 0xFF8D6E63,
            previewColorEnd = 0xFF4E342E
        )
    )

    fun instantiateProject(
        templateId: String,
        projectTitle: String? = null,
        aspectRatio: ProjectAspectRatio? = null,
        folderId: String? = null
    ): DocumentaryProject {
        val tpl = allTemplates.firstOrNull { it.id == templateId } ?: allTemplates.first()
        var project = DocumentaryProject(
            title = projectTitle?.takeIf { it.isNotBlank() } ?: tpl.title,
            description = tpl.subtitle,
            folderId = folderId,
            templateId = tpl.id,
            settings = ProjectSettings(aspectRatio = aspectRatio ?: tpl.aspectRatio)
        )

        fun addTo(type: TrackType, clip: TimelineClip) {
            val track = project.tracks.first { it.type == type }
            project = TimelineEngine.addClip(project, track.id, clip)
        }

        // Common subtle accent bar shape for Vox editorial look
        addTo(
            TrackType.SHAPES,
            TimelineClip(
                trackId = "trk_shapes",
                label = "Editorial Accent Bar",
                startMs = 300L,
                durationMs = 4500L,
                transform = ClipTransform(positionX = 0.5f, positionY = 0.63f, widthFraction = 0.36f, heightFraction = 0.015f),
                payload = ClipPayload.Shape(
                    ShapeClipData(
                        kind = ShapeKind.HIGHLIGHT_BAR,
                        fillColorArgb = tpl.category.accentHex,
                        strokeWidthPx = 0f,
                        cornerRadiusPx = 6f,
                        drawProgressEnabled = true
                    )
                ),
                presetIn = AnimationPresetRef(AnimationPreset.WIPE, 600L)
            )
        )

        // Category-specific centerpiece interactive scene
        when (tpl.category) {
            TemplateCategory.GEOGRAPHY, TemplateCategory.MAP_EXPLAINER, TemplateCategory.MILITARY_HISTORY -> {
                addTo(
                    TrackType.MAPS,
                    TimelineClip(
                        trackId = "trk_maps",
                        label = "Animated Map Sequence",
                        startMs = 0L,
                        durationMs = 14_000L,
                        payload = ClipPayload.MapScene(
                            MapSceneData(
                                style = if (tpl.category == TemplateCategory.MILITARY_HISTORY) MapStyle.ARCHIVE_SEPIA else MapStyle.EDITORIAL_LIGHT,
                                pins = listOf(
                                    MapPin(label = "Addis Ababa", subtitle = "Origin", location = GeoPoint(9.03, 38.74), colorArgb = 0xFFD93025, appearAtMs = 300L),
                                    MapPin(label = "Djibouti", subtitle = "Maritime Hub", location = GeoPoint(11.58, 43.15), colorArgb = 0xFF29A89B, appearAtMs = 2800L)
                                ),
                                routes = listOf(
                                    MapRoute(
                                        label = "Trade Corridor",
                                        points = listOf(GeoPoint(9.03, 38.74), GeoPoint(9.59, 41.86), GeoPoint(11.58, 43.15)),
                                        colorArgb = tpl.category.accentHex,
                                        strokeWidthPx = 7f,
                                        isDotted = tpl.category == TemplateCategory.MILITARY_HISTORY,
                                        showArrowHead = true,
                                        vehicle = if (tpl.category == TemplateCategory.MAP_EXPLAINER) MapVehicleType.SHIP else MapVehicleType.MARKER_DOT,
                                        startDrawAtMs = 1200L,
                                        drawDurationMs = 4200L
                                    )
                                ),
                                regions = listOf(
                                    MapRegion(
                                        label = "Horn of Africa Focus",
                                        points = listOf(
                                            GeoPoint(12.2, 36.5), GeoPoint(12.5, 44.0),
                                            GeoPoint(6.0, 44.5), GeoPoint(5.8, 36.2)
                                        ),
                                        fillColorArgb = 0x2629A89B,
                                        borderColorArgb = 0xFF29A89B,
                                        appearAtMs = 600L
                                    )
                                ),
                                cameraKeyframes = listOf(
                                    MapCameraKeyframe(timeMs = 0L, center = GeoPoint(10.0, 40.5), zoom = 4.5),
                                    MapCameraKeyframe(timeMs = 5500L, center = GeoPoint(10.4, 41.2), zoom = 6.2),
                                    MapCameraKeyframe(timeMs = 12_000L, center = GeoPoint(11.58, 43.15), zoom = 7.0)
                                )
                            )
                        )
                    )
                )
            }

            TemplateCategory.AVIATION_HISTORY -> {
                addTo(
                    TrackType.MAPS,
                    TimelineClip(
                        trackId = "trk_maps",
                        label = "Flight Path Reconstruction",
                        startMs = 0L,
                        durationMs = 14_000L,
                        payload = ClipPayload.MapScene(
                            MapSceneData(
                                style = MapStyle.NIGHT_DOC,
                                pins = listOf(
                                    MapPin(label = "ADD", subtitle = "Departure", location = GeoPoint(8.98, 38.80), colorArgb = 0xFF29A89B, appearAtMs = 200L),
                                    MapPin(label = "LHR", subtitle = "Destination", location = GeoPoint(51.47, -0.45), colorArgb = 0xFFF4C542, appearAtMs = 3500L)
                                ),
                                routes = listOf(
                                    MapRoute(
                                        label = "Great Circle Path",
                                        points = listOf(
                                            GeoPoint(8.98, 38.80),
                                            GeoPoint(26.0, 26.0),
                                            GeoPoint(41.9, 12.5),
                                            GeoPoint(51.47, -0.45)
                                        ),
                                        colorArgb = 0xFFF4C542,
                                        strokeWidthPx = 6f,
                                        isDotted = true,
                                        vehicle = MapVehicleType.AIRPLANE,
                                        startDrawAtMs = 900L,
                                        drawDurationMs = 7000L
                                    )
                                ),
                                cameraKeyframes = listOf(
                                    MapCameraKeyframe(timeMs = 0L, center = GeoPoint(28.0, 20.0), zoom = 2.8),
                                    MapCameraKeyframe(timeMs = 10_000L, center = GeoPoint(35.0, 15.0), zoom = 3.6)
                                )
                            )
                        )
                    )
                )
            }

            TemplateCategory.CRIME_INVESTIGATION, TemplateCategory.EVIDENCE_INVESTIGATION, TemplateCategory.MYSTERY -> {
                val itemA = EvidenceItem(
                    id = "evi_a", kind = EvidenceItemKind.DATE_LABEL, title = "OCTOBER 14",
                    subtitle = "First recorded report", x = 0.22f, y = 0.28f, width = 0.20f, height = 0.16f, rotationDeg = -3f, appearAtMs = 200L
                )
                val itemB = EvidenceItem(
                    id = "evi_b", kind = EvidenceItemKind.DOCUMENT, title = "ARCHIVE DISPATCH #14",
                    subtitle = "Redacted memorandum", x = 0.52f, y = 0.45f, width = 0.25f, height = 0.28f, rotationDeg = 2f, accentColorArgb = 0xFFF9F4E8, appearAtMs = 800L
                )
                val itemC = EvidenceItem(
                    id = "evi_c", kind = EvidenceItemKind.TEXT_NOTE, title = "KEY QUESTION",
                    subtitle = "Why was page 3 missing?", x = 0.80f, y = 0.32f, width = 0.21f, height = 0.20f, rotationDeg = -2f, accentColorArgb = 0xFFFFEE93, appearAtMs = 1400L
                )
                addTo(
                    TrackType.SHAPES,
                    TimelineClip(
                        trackId = "trk_shapes",
                        label = "Evidence Board Scene",
                        startMs = 0L,
                        durationMs = 14_000L,
                        payload = ClipPayload.EvidenceBoard(
                            EvidenceBoardData(
                                items = listOf(itemA, itemB, itemC),
                                connections = listOf(
                                    EvidenceConnection(fromItemId = itemA.id, toItemId = itemB.id, label = "Filed", startDrawAtMs = 1400L, drawDurationMs = 900L),
                                    EvidenceConnection(fromItemId = itemB.id, toItemId = itemC.id, isArrow = true, label = "Leads to", startDrawAtMs = 2600L, drawDurationMs = 900L)
                                ),
                                cameraKeyframes = listOf(
                                    KeyframeTrack(
                                        AnimatableProperty.CAMERA_ZOOM,
                                        listOf(Keyframe(timeMs = 0L, value = 1.0f), Keyframe(timeMs = 6000L, value = 1.25f))
                                    )
                                )
                            )
                        )
                    )
                )
            }

            else -> {
                addTo(
                    TrackType.SHAPES,
                    TimelineClip(
                        trackId = "trk_shapes",
                        label = "Chronology Sequence",
                        startMs = 4500L,
                        durationMs = 11_000L,
                        payload = ClipPayload.ChronologyTimeline(
                            ChronologyData(
                                layout = ChronologyLayout.HORIZONTAL,
                                lineColorArgb = tpl.category.accentHex,
                                events = listOf(
                                    ChronologyEvent(dateLabel = "1945", title = "Turning Point", description = "Edit this milestone with your research.", isHighlighted = false, accentColorArgb = tpl.category.accentHex),
                                    ChronologyEvent(dateLabel = "1968", title = "New Consensus", description = "Add photos or location notes.", isHighlighted = true, accentColorArgb = 0xFF29A89B),
                                    ChronologyEvent(dateLabel = "1991", title = "Modern Era", description = "Highlight statistics or dates.", isHighlighted = false, accentColorArgb = tpl.category.accentHex),
                                    ChronologyEvent(dateLabel = "TODAY", title = "Lasting Impact", description = "Connect history to the present.", isHighlighted = false, accentColorArgb = 0xFF202124)
                                )
                            )
                        ),
                        transitionIn = TransitionSpec(TransitionType.CROSS_DISSOLVE, 500L)
                    )
                )
            }
        }

        // Opening Editorial Headline
        addTo(
            TrackType.TEXT,
            TimelineClip(
                trackId = "trk_text",
                label = "Opening Headline",
                startMs = 0L,
                durationMs = 4800L,
                transform = ClipTransform(positionX = 0.5f, positionY = 0.48f),
                payload = ClipPayload.Text(
                    TextClipData(
                        text = tpl.title.uppercase(),
                        preset = TypographyPreset.EDITORIAL_HEADLINE,
                        fontSizeSp = 46f,
                        isBold = true,
                        textColorArgb = 0xFFFFFFFF,
                        backgroundColorArgb = 0xCC1B1E26,
                        accentColorArgb = tpl.category.accentHex,
                        animationStyle = TextAnimationStyle.TRACKING
                    )
                ),
                presetIn = AnimationPresetRef(AnimationPreset.SLIDE_IN, 650L, slideDirection = SlideDirection.UP),
                presetOut = AnimationPresetRef(AnimationPreset.FADE_OUT, 450L)
            )
        )

        // Category Date / Label badge
        addTo(
            TrackType.TEXT,
            TimelineClip(
                trackId = "trk_text",
                label = "Category Tag",
                startMs = 500L,
                durationMs = 4200L,
                transform = ClipTransform(positionX = 0.5f, positionY = 0.34f),
                payload = ClipPayload.Text(
                    TextClipData(
                        text = tpl.category.displayName.uppercase(),
                        preset = TypographyPreset.LOCATION_LABEL,
                        fontSizeSp = 18f,
                        isBold = true,
                        letterSpacingEm = 0.14f,
                        textColorArgb = 0xFFFFFFFF,
                        backgroundColorArgb = tpl.category.accentHex,
                        animationStyle = TextAnimationStyle.TYPEWRITER
                    )
                )
            )
        )

        // Editable Statistic / Lower-third closer
        addTo(
            TrackType.TEXT,
            TimelineClip(
                trackId = "trk_text",
                label = "Closing Stat / Quote",
                startMs = 15_000L,
                durationMs = 5000L,
                transform = ClipTransform(positionX = 0.5f, positionY = 0.5f),
                payload = ClipPayload.Text(
                    TextClipData(
                        text = if (tpl.category == TemplateCategory.SCIENCE) "100%" else "Replace with your key thesis statement.",
                        preset = if (tpl.category == TemplateCategory.SCIENCE) TypographyPreset.STATISTIC else TypographyPreset.CHAPTER_TITLE,
                        fontSizeSp = if (tpl.category == TemplateCategory.SCIENCE) 72f else 34f,
                        isBold = true,
                        textColorArgb = 0xFFFFFFFF,
                        accentColorArgb = 0xFFF4C542,
                        animationStyle = if (tpl.category == TemplateCategory.SCIENCE) TextAnimationStyle.COUNTER else TextAnimationStyle.QUOTE_MARKS,
                        counterStart = 0.0,
                        counterEnd = 84.0,
                        counterSuffix = "%"
                    )
                ),
                presetIn = AnimationPresetRef(AnimationPreset.POP_IN, 550L)
            )
        )

        // Subtitle starter track cue (editable)
        addTo(
            TrackType.SUBTITLES,
            TimelineClip(
                trackId = "trk_subtitles",
                label = "Narration Captions",
                startMs = 0L,
                durationMs = 20_000L,
                payload = ClipPayload.Subtitle(
                    SubtitleTrackData(
                        cues = listOf(
                            SubtitleCue(index = 1, startMs = 400L, endMs = 4200L, text = "Every story leaves a trail of evidence."),
                            SubtitleCue(index = 2, startMs = 4800L, endMs = 9500L, text = "Edit these captions or import an SRT file.")
                        )
                    )
                )
            )
        )

        return project
    }
}
