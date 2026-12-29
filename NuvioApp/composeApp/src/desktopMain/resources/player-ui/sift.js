/* Nuvio Sift Desktop WebView2 Controller */

const siftAiCaptionEl = document.getElementById("siftAiCaption");
const siftDubtitleMeterEl = document.getElementById("siftDubtitleMeter");
const siftDubtitleMeterText = document.getElementById("siftDubtitleMeterText");
const siftFinishTimeEl = document.getElementById("siftFinishTime");

const siftSceneShieldEl = document.getElementById("siftSceneShield");
const siftShieldCategoryEl = document.getElementById("siftShieldCategory");
const siftShieldSubEl = document.getElementById("siftShieldSub");
const siftShieldSummaryBox = document.getElementById("siftShieldSummaryBox");
const siftShieldSummaryText = document.getElementById("siftShieldSummaryText");
const siftShieldDialogueBox = document.getElementById("siftShieldDialogueBox");
const siftShieldSkipBtn = document.getElementById("siftShieldSkipBtn");
const siftShieldShowBtn = document.getElementById("siftShieldShowBtn");

const siftScenePromptEl = document.getElementById("siftScenePrompt");
const siftPromptTitleEl = document.getElementById("siftPromptTitle");
const siftPromptMetaEl = document.getElementById("siftPromptMeta");
const siftPromptSkipBtn = document.getElementById("siftPromptSkipBtn");
const siftPromptHideBtn = document.getElementById("siftPromptHideBtn");
const siftPromptShowBtn = document.getElementById("siftPromptShowBtn");

const siftSceneSummaryEl = document.getElementById("siftSceneSummary");
const siftSummaryTitleEl = document.getElementById("siftSummaryTitle");
const siftSummaryAiBox = document.getElementById("siftSummaryAiBox");
const siftSummaryAiText = document.getElementById("siftSummaryAiText");
const siftSummaryDialogueBox = document.getElementById("siftSummaryDialogueBox");
const siftSummaryRewindBtn = document.getElementById("siftSummaryRewindBtn");
const siftSummaryCloseBtn = document.getElementById("siftSummaryCloseBtn");

const siftFlagBarEl = document.getElementById("siftFlagBar");
const siftFlagToggleBtn = document.getElementById("siftFlagToggleBtn");
const siftFlagLast30Btn = document.getElementById("siftFlagLast30Btn");
const siftFlagManageBtn = document.getElementById("siftFlagManageBtn");

const siftFlagModalEl = document.getElementById("siftFlagModal");
const siftFlagModalTitle = document.getElementById("siftFlagModalTitle");
const siftFlagCloseBtn = document.getElementById("siftFlagCloseBtn");
const siftFlagStartInput = document.getElementById("siftFlagStartInput");
const siftFlagEndInput = document.getElementById("siftFlagEndInput");
const siftFlagCaptureStartBtn = document.getElementById("siftFlagCaptureStartBtn");
const siftFlagCaptureEndBtn = document.getElementById("siftFlagCaptureEndBtn");
const siftFlagNoteInput = document.getElementById("siftFlagNoteInput");
const siftFlagShareCheck = document.getElementById("siftFlagShareCheck");
const siftFlagErrorEl = document.getElementById("siftFlagError");
const siftFlagCancelBtn = document.getElementById("siftFlagCancelBtn");
const siftFlagSaveBtn = document.getElementById("siftFlagSaveBtn");
const siftSegListEl = document.getElementById("siftSegList");
const siftSegSectionTitle = document.getElementById("siftSegSectionTitle");
const siftSourceBreakdownEl = document.getElementById("siftSourceBreakdown");
const siftPcScanStatusEl = document.getElementById("siftPcScanStatus");
const siftPcScanFullBtn = document.getElementById("siftPcScanFullBtn");
const siftSyncDevicesBtn = document.getElementById("siftSyncDevicesBtn");
const siftLanTvIpInput = document.getElementById("siftLanTvIpInput");
const siftCatButtons = Array.from(document.querySelectorAll(".sift-flag-chip[data-sift-cat]"));

const siftSeekPreviewEl = document.getElementById("siftSeekPreview");
const siftSeekThumbImg = document.getElementById("siftSeekThumbImg");
const siftSeekThumbPlaceholder = document.getElementById("siftSeekThumbPlaceholder");
const siftSeekClockEl = document.getElementById("siftSeekClock");
const siftSeekDeltaEl = document.getElementById("siftSeekDelta");
const siftSubtitlesDubSummaryEl = document.getElementById("siftSubtitlesDubSummary");
const siftSourceControlsEl = document.getElementById("siftSourceControls");
const siftSourceSortRowEl = document.getElementById("siftSourceSortRow");
const siftSourceBadgeRowEl = document.getElementById("siftSourceBadgeRow");

// The same three switches the iPhone player has. Each one needs the one before it.
const siftProfanityToggles = [
  { el: document.getElementById("siftRemoveProfanity"), key: "removeProfanity", needs: [] },
  { el: document.getElementById("siftMuteProfanity"), key: "muteProfanity", needs: ["removeProfanity"] },
  { el: document.getElementById("siftListenToAudio"), key: "listenToAudio", needs: ["removeProfanity", "muteProfanity"] },
];

const SIFT_SORT_MODES = [
  ["DEFAULT", "Smart"],
  ["DUAL_AUDIO", "Dual Audio"],
  ["QUALITY", "Quality"],
  ["SIZE_DESC", "Size ↓"],
  ["SIZE_ASC", "Size ↑"],
  ["MOST_BADGES", "Most Badges"],
];

let siftFlagModalOpen = false;
let siftSelectedCategory = "nudity";
let siftEditingSegmentId = "";
let siftSeekHoverActive = false;
let siftSeekHoverRatio = 0.5;
let siftLastPreviewSentMs = -1;
let siftPreviewTimer = 0;

const currentSift = () => (state && state.sift && typeof state.sift === "object" ? state.sift : {});

const siftFormatClock = ms => {
  const totalSec = Math.max(0, Math.floor((Number(ms) || 0) / 1000));
  const h = Math.floor(totalSec / 3600);
  const m = Math.floor((totalSec % 3600) / 60);
  const s = totalSec % 60;
  const sp = String(s).padStart(2, "0");
  if (h > 0) return `${h}:${String(m).padStart(2, "0")}:${sp}`;
  return `${m}:${sp}`;
};

const siftParseClockMs = raw => {
  const cleaned = String(raw || "").trim();
  if (!cleaned) return null;
  const parts = cleaned.split(":").map(p => p.trim());
  if (parts.length === 1) {
    const sec = Number(parts[0]);
    return Number.isFinite(sec) && sec >= 0 ? Math.round(sec * 1000) : null;
  }
  if (parts.length === 2) {
    const m = Number(parts[0]);
    const s = Number(parts[1]);
    if (!Number.isFinite(m) || !Number.isFinite(s) || m < 0 || s < 0 || s >= 60) return null;
    return Math.round((m * 60 + s) * 1000);
  }
  if (parts.length === 3) {
    const h = Number(parts[0]);
    const m = Number(parts[1]);
    const s = Number(parts[2]);
    if (!Number.isFinite(h) || !Number.isFinite(m) || !Number.isFinite(s) || h < 0 || m < 0 || m >= 60 || s < 0 || s >= 60) return null;
    return Math.round((h * 3600 + m * 60 + s) * 1000);
  }
  return null;
};

const setSiftCategory = cat => {
  siftSelectedCategory = cat || "nudity";
  siftCatButtons.forEach(btn => {
    btn.classList.toggle("selected", btn.dataset.siftCat === siftSelectedCategory);
  });
};

const renderSiftSegmentsList = () => {
  if (!siftSegListEl) return;
  const s = currentSift();
  const segments = Array.isArray(s.segments) ? s.segments : [];
  if (siftSegSectionTitle) {
    siftSegSectionTitle.textContent = `Flagged scenes for this title (${segments.length})`;
  }
  if (siftSourceBreakdownEl) {
    siftSourceBreakdownEl.textContent = "";
    const pills = [
      ["Your Skip Cache", Number(s.userCount) || 0],
      ["Nuvio Community", Number(s.communityCount) || 0],
      ["Online DB", Number(s.onlineDbCount) || 0],
      ["Subtitle Clues", Number(s.subtitleCount) || 0],
      ["PC AI Visual", Number(s.visualCount) || 0],
    ];
    pills.forEach(([label, count]) => {
      const p = document.createElement("span");
      p.className = `sift-source-pill${count > 0 ? " active" : ""}`;
      p.textContent = `${label}: ${count}`;
      siftSourceBreakdownEl.appendChild(p);
    });
  }
  if (siftPcScanFullBtn) {
    siftPcScanFullBtn.textContent = s.pcFullScanRunning ? "Stop Scan" : "Scan Full Title (PC AI)";
  }
  if (siftPcScanStatusEl) {
    const st = String(s.pcAiScanStatus || "");
    siftPcScanStatusEl.hidden = !st;
    if (st) siftPcScanStatusEl.textContent = st;
  }
  if (siftLanTvIpInput && !siftLanTvIpInput.value && s.lanTvIp) {
    siftLanTvIpInput.value = s.lanTvIp;
  }
  siftSegListEl.textContent = "";
  if (segments.length === 0) {
    const empty = document.createElement("div");
    empty.className = "sift-seg-meta";
    empty.textContent = "No scenes flagged yet. Enter start & end times above or use Flag Scene during playback.";
    siftSegListEl.appendChild(empty);
    return;
  }
  segments.forEach(seg => {
    const row = document.createElement("div");
    row.className = "sift-seg-item";

    const info = document.createElement("div");
    info.className = "sift-seg-info";
    const range = document.createElement("div");
    range.className = "sift-seg-range";
    range.textContent = `${seg.startClock || siftFormatClock(seg.startMs)} – ${seg.endClock || siftFormatClock(seg.endMs)} · ${seg.categoryLabel || "Scene"}`;
    const meta = document.createElement("div");
    meta.className = "sift-seg-meta";
    meta.textContent = [seg.sourceLabel, seg.note].filter(Boolean).join(" · ");
    info.appendChild(range);
    info.appendChild(meta);
    row.appendChild(info);

    const actions = document.createElement("div");
    actions.className = "sift-seg-actions";

    const jumpBtn = document.createElement("button");
    jumpBtn.type = "button";
    jumpBtn.className = "sift-btn small";
    jumpBtn.textContent = "Jump";
    jumpBtn.addEventListener("click", e => {
      e.stopPropagation();
      send("siftFlagJump", Number(seg.startMs) || 0);
      closeSiftFlagModal();
    });
    actions.appendChild(jumpBtn);

    if (seg.isUser) {
      const editBtn = document.createElement("button");
      editBtn.type = "button";
      editBtn.className = "sift-btn small";
      editBtn.textContent = "Edit";
      editBtn.addEventListener("click", e => {
        e.stopPropagation();
        siftEditingSegmentId = String(seg.id || "");
        if (siftFlagModalTitle) siftFlagModalTitle.textContent = "Edit Flagged Scene";
        if (siftFlagStartInput) siftFlagStartInput.value = seg.startClock || siftFormatClock(seg.startMs);
        if (siftFlagEndInput) siftFlagEndInput.value = seg.endClock || siftFormatClock(seg.endMs);
        if (siftFlagNoteInput) siftFlagNoteInput.value = seg.note || "";
        setSiftCategory(seg.category || "nudity");
        if (siftFlagErrorEl) siftFlagErrorEl.hidden = true;
      });
      actions.appendChild(editBtn);

      const delBtn = document.createElement("button");
      delBtn.type = "button";
      delBtn.className = "sift-btn small danger";
      delBtn.textContent = "Delete";
      delBtn.addEventListener("click", e => {
        e.stopPropagation();
        send(`siftFlagDelete:${seg.id}`, 0);
      });
      actions.appendChild(delBtn);
    }

    row.appendChild(actions);
    siftSegListEl.appendChild(row);
  });
};

const openSiftFlagModal = ({ title = "Flag / Manage Scenes", startMs = null, endMs = null, category = "nudity", note = "", replaceId = "" } = {}) => {
  if (!siftFlagModalEl) return;
  const s = currentSift();
  const nowMs = Math.max(0, Number(state.positionMs) || 0);
  const resolvedStart = startMs != null ? startMs : nowMs;
  const resolvedEnd = endMs != null ? endMs : Math.min(Math.max(Number(state.durationMs) || (resolvedStart + 30000), resolvedStart + 30000), resolvedStart + 30000);
  siftEditingSegmentId = replaceId || "";
  if (siftFlagModalTitle) siftFlagModalTitle.textContent = title;
  if (siftFlagStartInput) siftFlagStartInput.value = siftFormatClock(resolvedStart);
  if (siftFlagEndInput) siftFlagEndInput.value = siftFormatClock(resolvedEnd);
  if (siftFlagNoteInput) siftFlagNoteInput.value = note || "";
  if (siftFlagShareCheck) siftFlagShareCheck.checked = s.sceneSkipCommunityShare !== false;
  if (siftFlagErrorEl) {
    siftFlagErrorEl.textContent = "";
    siftFlagErrorEl.hidden = true;
  }
  setSiftCategory(category);
  renderSiftSegmentsList();
  siftFlagModalOpen = true;
  siftFlagModalEl.hidden = false;
  siftFlagModalEl.classList.remove("modal-closing");
  siftFlagModalEl.classList.add("modal-visible");
  root.classList.add("modal-open");
  send("keepChromeVisible", 0);
  if (siftFlagStartInput) {
    window.setTimeout(() => {
      try {
        (endMs != null && siftFlagEndInput ? siftFlagEndInput : siftFlagStartInput).focus();
      } catch (_) {}
    }, 40);
  }
};

const closeSiftFlagModal = () => {
  if (!siftFlagModalEl || !siftFlagModalOpen) return;
  siftFlagModalOpen = false;
  siftFlagModalEl.classList.remove("modal-visible");
  siftFlagModalEl.hidden = true;
  siftEditingSegmentId = "";
  if (!activeModal) root.classList.remove("modal-open");
  focusShortcutRoot();
};

const applySiftAiCaptionStyle = () => {
  if (!siftAiCaptionEl) return;
  const style = state && state.subtitleStyle ? state.subtitleStyle : {};
  const sizeSp = Number(style.fontSizeSp) || 18;
  siftAiCaptionEl.style.fontSize = `${Math.max(16, Math.min(40, Math.round(sizeSp * 1.25)))}px`;
  if (style.bold) {
    siftAiCaptionEl.style.fontWeight = "700";
  } else {
    siftAiCaptionEl.style.fontWeight = "600";
  }
  if (style.textColor) {
    const parsed = parseArgb(style.textColor);
    siftAiCaptionEl.style.color = parsed.css;
  }
};

const renderSiftOverlays = () => {
  const s = currentSift();

  // 1. AI Live Captions / Auto-generated Dubtitle
  if (siftAiCaptionEl) {
    const showCaption = Boolean(s.aiCaptionActive && s.aiCaption);
    siftAiCaptionEl.hidden = !showCaption;
    if (showCaption) {
      applySiftAiCaptionStyle();
      if (siftAiCaptionEl.textContent !== s.aiCaption) {
        siftAiCaptionEl.textContent = s.aiCaption;
      }
    }
  }

  // 2. Dubtitle Match Meter pill + persistent Subtitles modal header summary
  if (siftDubtitleMeterEl && siftDubtitleMeterText) {
    const showMeter = Boolean(s.dubtitleMeterActive && s.dubtitleMeterLabel);
    siftDubtitleMeterEl.hidden = !showMeter;
    if (showMeter && siftDubtitleMeterText.textContent !== s.dubtitleMeterLabel) {
      siftDubtitleMeterText.textContent = s.dubtitleMeterLabel;
    }
  }
  if (siftSubtitlesDubSummaryEl) {
    const dubSummary = String(s.dubtitleCheckSummary || "");
    siftSubtitlesDubSummaryEl.hidden = !dubSummary;
    if (dubSummary && siftSubtitlesDubSummaryEl.textContent !== dubSummary) {
      siftSubtitlesDubSummaryEl.textContent = dubSummary;
    }
  }

  siftProfanityToggles.forEach(({ el, key, needs }) => {
    if (!el) return;
    const on = s[key] === true;
    el.hidden = !needs.every(name => s[name] === true);
    el.setAttribute("aria-pressed", on ? "true" : "false");
    el.lastElementChild.textContent = on ? (state.onLabel || "On") : (state.offLabel || "Off");
  });

  // 2b. In-Player Sources Sort + Multi-Badge Filter bar
  if (siftSourceControlsEl && siftSourceSortRowEl && siftSourceBadgeRowEl) {
    const totalSources = Number(s.sourceTotalCount) || 0;
    const badgeOpts = Array.isArray(s.sourceBadgeOptions) ? s.sourceBadgeOptions : [];
    const selectedBadges = new Set(Array.isArray(s.sourceSelectedBadges) ? s.sourceSelectedBadges : []);
    const activeSort = String(s.sourceSortMode || "DEFAULT");
    siftSourceControlsEl.hidden = totalSources <= 1 && selectedBadges.size === 0;
    if (!siftSourceControlsEl.hidden) {
      const sortKey = `${activeSort}|${selectedBadges.size}|${s.sourceMatchedCount}/${totalSources}`;
      if (siftSourceSortRowEl.dataset.renderKey !== sortKey) {
        siftSourceSortRowEl.dataset.renderKey = sortKey;
        siftSourceSortRowEl.textContent = "";
        SIFT_SORT_MODES.forEach(([mode, label]) => {
          const btn = document.createElement("button");
          btn.type = "button";
          btn.className = `sift-src-chip${activeSort === mode ? " active" : ""}`;
          btn.textContent = label;
          btn.addEventListener("click", e => {
            e.stopPropagation();
            send(`siftSourceSort:${mode}`, 0);
          });
          siftSourceSortRowEl.appendChild(btn);
        });
        if (activeSort !== "DEFAULT" || selectedBadges.size > 0) {
          const clr = document.createElement("button");
          clr.type = "button";
          clr.className = "sift-src-chip clear";
          clr.textContent = `Clear (${s.sourceMatchedCount}/${totalSources})`;
          clr.addEventListener("click", e => {
            e.stopPropagation();
            send("siftSourceFilterClear", 0);
          });
          siftSourceSortRowEl.appendChild(clr);
        }
      }
      const badgeKey = badgeOpts.map(b => `${b.key}:${b.count}:${selectedBadges.has(b.key) ? 1 : 0}`).join("|");
      if (siftSourceBadgeRowEl.dataset.renderKey !== badgeKey) {
        siftSourceBadgeRowEl.dataset.renderKey = badgeKey;
        siftSourceBadgeRowEl.textContent = "";
        badgeOpts.forEach(opt => {
          const btn = document.createElement("button");
          btn.type = "button";
          const isSel = selectedBadges.has(opt.key);
          btn.className = `sift-src-chip badge${isSel ? " active" : ""}`;
          btn.textContent = `${opt.label} (${opt.count})`;
          btn.addEventListener("click", e => {
            e.stopPropagation();
            send(`siftSourceBadge:${opt.key}`, 0);
          });
          siftSourceBadgeRowEl.appendChild(btn);
        });
      }
    }
  }

  // 3. Finish Time ("Ends 10:42 PM")
  if (siftFinishTimeEl) {
    const ft = String(s.finishTimeLabel || "");
    siftFinishTimeEl.hidden = !ft;
    if (ft) siftFinishTimeEl.textContent = `• ${ft}`;
  }

  // 4. Scene Skip Dark Shield (Hide & Mute)
  const hidden = s.sceneSkipEnabled ? s.hiddenScene : null;
  if (siftSceneShieldEl) {
    siftSceneShieldEl.hidden = !hidden;
    if (hidden) {
      if (siftShieldCategoryEl) siftShieldCategoryEl.textContent = `${hidden.categoryLabel || "Adult scene"} hidden · Audio muted`;
      if (siftShieldSubEl) {
        const rem = Math.max(0, Number(hidden.remainingSec) || 0);
        siftShieldSubEl.textContent = `${hidden.sourceLabel || "Sift"} · Ends in ${rem}s`;
      }
      if (siftShieldSummaryBox && siftShieldSummaryText) {
        if (hidden.aiSummary) {
          siftShieldSummaryBox.hidden = false;
          siftShieldSummaryText.textContent = hidden.aiSummary;
        } else if (hidden.aiSummaryPending) {
          siftShieldSummaryBox.hidden = false;
          siftShieldSummaryText.textContent = "Generating scene summary…";
        } else {
          siftShieldSummaryBox.hidden = true;
        }
      }
      if (siftShieldDialogueBox) {
        const lines = Array.isArray(hidden.missedDialogue) ? hidden.missedDialogue : [];
        siftShieldDialogueBox.hidden = lines.length === 0;
        if (lines.length > 0) {
          siftShieldDialogueBox.textContent = "";
          lines.forEach(line => {
            const d = document.createElement("div");
            d.textContent = line;
            siftShieldDialogueBox.appendChild(d);
          });
        }
      }
    }
  }

  // 5. Pre-scene Skip Prompt Card
  const prompt = s.sceneSkipEnabled && !hidden ? s.upcomingPrompt : null;
  if (siftScenePromptEl) {
    siftScenePromptEl.hidden = !prompt;
    if (prompt) {
      if (siftPromptTitleEl) siftPromptTitleEl.textContent = `${prompt.categoryLabel || "Scene"} ahead`;
      if (siftPromptMetaEl) {
        siftPromptMetaEl.textContent = `${prompt.sourceLabel || "Sift"} · ${prompt.startClock}–${prompt.endClock} (${prompt.durationSec}s)`;
      }
    }
  }

  // 6. Post-skip Summary Card
  const summary = s.sceneSkipEnabled && !hidden && !prompt ? s.skippedSummary : null;
  if (siftSceneSummaryEl) {
    siftSceneSummaryEl.hidden = !summary;
    if (summary) {
      if (siftSummaryTitleEl) siftSummaryTitleEl.textContent = `Skipped · ${summary.categoryLabel || "Scene"}`;
      if (siftSummaryAiBox && siftSummaryAiText) {
        siftSummaryAiBox.hidden = !summary.aiSummary;
        if (summary.aiSummary) siftSummaryAiText.textContent = summary.aiSummary;
      }
      if (siftSummaryDialogueBox) {
        const lines = Array.isArray(summary.missedDialogue) ? summary.missedDialogue : [];
        siftSummaryDialogueBox.hidden = lines.length === 0;
        if (lines.length > 0) {
          siftSummaryDialogueBox.textContent = "";
          lines.forEach(line => {
            const d = document.createElement("div");
            d.textContent = line;
            siftSummaryDialogueBox.appendChild(d);
          });
        }
      }
    }
  }

  // 7. In-player Flag Scene Quick Bar
  if (siftFlagBarEl) {
    const showBar = Boolean(s.sceneSkipEnabled && !hidden);
    siftFlagBarEl.hidden = !showBar;
    if (showBar) {
      const flagging = Number(s.flaggingStartMs) >= 0;
      if (siftFlagToggleBtn) {
        siftFlagToggleBtn.classList.toggle("recording", flagging);
        siftFlagToggleBtn.textContent = flagging
          ? `End Flag (${s.flaggingStartClock || siftFormatClock(s.flaggingStartMs)})`
          : "Flag Scene";
      }
      if (siftFlagManageBtn) {
        const count = Number(s.segmentCount) || 0;
        const summary = String(s.sourceSummary || "");
        siftFlagManageBtn.textContent = count > 0
          ? (summary ? `Manual · Scenes (${count}: ${summary})` : `Manual · Scenes (${count})`)
          : (s.pcAiScanActive ? "Manual · PC AI…" : "Manual / Scenes");
      }
    }
  }

  if (siftFlagModalOpen) {
    renderSiftSegmentsList();
  }

  // 8. Seek Thumbnail Preview (60fps local clock + 0ms storyboard frame from Kotlin)
  if (siftSeekPreviewEl) {
    const durMs = Math.max(0, Number(state.durationMs) || 0);
    const activeTargetMs = isScrubbing
      ? scrubPositionMs
      : (siftSeekHoverActive && durMs > 0 ? Math.round(siftSeekHoverRatio * durMs) : Number(s.seekPreviewTimeMs));
    const showPreview = Boolean(s.seekPreviewEnabled && (siftSeekHoverActive || isScrubbing) && activeTargetMs >= 0);
    siftSeekPreviewEl.hidden = !showPreview;
    if (showPreview) {
      const rect = seek.getBoundingClientRect();
      const rootRect = root.getBoundingClientRect();
      if (rect.width > 0) {
        const ratio = isScrubbing && durMs > 0
          ? Math.max(0, Math.min(1, scrubPositionMs / durMs))
          : siftSeekHoverRatio;
        const centerX = (rect.left - rootRect.left) + ratio * rect.width;
        const clampedX = Math.max(108, Math.min(rootRect.width - 108, centerX));
        siftSeekPreviewEl.style.left = `${clampedX}px`;
      }
      const localClock = siftFormatClock(activeTargetMs);
      const deltaMs = activeTargetMs - (Number(state.positionMs) || 0);
      const localDelta = `${deltaMs >= 0 ? "+" : "-"}${siftFormatClock(Math.abs(deltaMs))}`;
      if (siftSeekClockEl) siftSeekClockEl.textContent = localClock;
      if (siftSeekDeltaEl) siftSeekDeltaEl.textContent = localDelta;
      if (s.seekPreviewDataUrl && siftSeekThumbImg) {
        if (siftSeekThumbImg.src !== s.seekPreviewDataUrl) {
          siftSeekThumbImg.src = s.seekPreviewDataUrl;
        }
        siftSeekThumbImg.hidden = false;
        if (siftSeekThumbPlaceholder) siftSeekThumbPlaceholder.hidden = true;
      } else {
        if (siftSeekThumbImg) siftSeekThumbImg.hidden = true;
        if (siftSeekThumbPlaceholder) {
          siftSeekThumbPlaceholder.hidden = false;
          siftSeekThumbPlaceholder.textContent = localClock;
        }
      }
    }
  }
};

// Wire interactive buttons
siftProfanityToggles.forEach(({ el, key }) => {
  if (el) el.addEventListener("click", e => {
    e.stopPropagation();
    send(el.id, currentSift()[key] === true ? 0 : 1);
  });
});
if (siftShieldSkipBtn) siftShieldSkipBtn.addEventListener("click", e => { e.stopPropagation(); send("siftSceneSkip", 0); });
if (siftShieldShowBtn) siftShieldShowBtn.addEventListener("click", e => { e.stopPropagation(); send("siftSceneShow", 0); });
if (siftPromptSkipBtn) siftPromptSkipBtn.addEventListener("click", e => { e.stopPropagation(); send("siftSceneSkip", 0); });
if (siftPromptHideBtn) siftPromptHideBtn.addEventListener("click", e => { e.stopPropagation(); send("siftSceneHide", 0); });
if (siftPromptShowBtn) siftPromptShowBtn.addEventListener("click", e => { e.stopPropagation(); send("siftSceneShow", 0); });
if (siftSummaryRewindBtn) siftSummaryRewindBtn.addEventListener("click", e => { e.stopPropagation(); send("siftSceneRewind", 0); });
if (siftSummaryCloseBtn) siftSummaryCloseBtn.addEventListener("click", e => { e.stopPropagation(); send("siftSceneDismissSummary", 0); });

if (siftFlagToggleBtn) {
  siftFlagToggleBtn.addEventListener("click", e => {
    e.stopPropagation();
    const s = currentSift();
    const startMs = Number(s.flaggingStartMs);
    if (startMs >= 0) {
      const nowMs = Math.max(startMs + 3000, Number(state.positionMs) || 0);
      openSiftFlagModal({ title: "Confirm Flagged Scene", startMs, endMs: nowMs });
    } else {
      send("siftFlagStart", 0);
    }
  });
}

if (siftFlagLast30Btn) {
  siftFlagLast30Btn.addEventListener("click", e => {
    e.stopPropagation();
    const nowMs = Math.max(5000, Number(state.positionMs) || 0);
    openSiftFlagModal({ title: "Confirm Last 30s Flag", startMs: Math.max(0, nowMs - 30000), endMs: nowMs });
  });
}

if (siftFlagManageBtn) {
  siftFlagManageBtn.addEventListener("click", e => {
    e.stopPropagation();
    openSiftFlagModal({ title: "Flag / Manage Scenes" });
  });
}

if (siftFlagCloseBtn) siftFlagCloseBtn.addEventListener("click", e => { e.stopPropagation(); closeSiftFlagModal(); });
if (siftFlagCancelBtn) {
  siftFlagCancelBtn.addEventListener("click", e => {
    e.stopPropagation();
    send("siftFlagCancel", 0);
    closeSiftFlagModal();
  });
}

if (siftFlagModalEl) {
  siftFlagModalEl.addEventListener("click", e => {
    if (e.target === siftFlagModalEl) closeSiftFlagModal();
  });
}

if (siftFlagCaptureStartBtn) {
  siftFlagCaptureStartBtn.addEventListener("click", e => {
    e.stopPropagation();
    if (siftFlagStartInput) siftFlagStartInput.value = siftFormatClock(state.positionMs || 0);
  });
}

if (siftFlagCaptureEndBtn) {
  siftFlagCaptureEndBtn.addEventListener("click", e => {
    e.stopPropagation();
    if (siftFlagEndInput) siftFlagEndInput.value = siftFormatClock(state.positionMs || 0);
  });
}

siftCatButtons.forEach(btn => {
  btn.addEventListener("click", e => {
    e.stopPropagation();
    setSiftCategory(btn.dataset.siftCat || "nudity");
  });
});

if (siftFlagSaveBtn) {
  siftFlagSaveBtn.addEventListener("click", e => {
    e.stopPropagation();
    const startMs = siftParseClockMs(siftFlagStartInput ? siftFlagStartInput.value : "");
    const endMs = siftParseClockMs(siftFlagEndInput ? siftFlagEndInput.value : "");
    if (startMs == null || endMs == null || endMs <= startMs) {
      if (siftFlagErrorEl) {
        siftFlagErrorEl.textContent = "Enter valid start & end times (MM:SS or HH:MM:SS) with end after start.";
        siftFlagErrorEl.hidden = false;
      }
      return;
    }
    const payload = {
      startMs,
      endMs,
      category: siftSelectedCategory,
      share: Boolean(siftFlagShareCheck && siftFlagShareCheck.checked),
      replaceId: siftEditingSegmentId || null,
      note: siftFlagNoteInput ? siftFlagNoteInput.value.trim() : "",
    };
    send(`siftFlagSave:${JSON.stringify(payload)}`, 0);
    closeSiftFlagModal();
  });
}

if (siftPcScanFullBtn) {
  siftPcScanFullBtn.addEventListener("click", e => {
    e.stopPropagation();
    send("siftPcScanFull", 0);
  });
}

if (siftSyncDevicesBtn) {
  siftSyncDevicesBtn.addEventListener("click", e => {
    e.stopPropagation();
    const ip = siftLanTvIpInput ? siftLanTvIpInput.value.trim() : "";
    send(`siftSyncScenesToDevices:${ip}`, 0);
  });
}

// Seek bar hover thumbnail preview
const requestSiftSeekPreview = targetMs => {
  const bucketed = Math.max(0, Math.floor(targetMs / 1000) * 1000);
  if (bucketed === siftLastPreviewSentMs) return;
  siftLastPreviewSentMs = bucketed;
  window.clearTimeout(siftPreviewTimer);
  siftPreviewTimer = window.setTimeout(() => {
    send("siftSeekPreview", bucketed);
  }, 60);
};

if (seek) {
  seek.addEventListener("pointermove", e => {
    const s = currentSift();
    if (!s.seekPreviewEnabled || !state.durationMs) return;
    const rect = seek.getBoundingClientRect();
    if (rect.width <= 0) return;
    const ratio = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
    siftSeekHoverActive = true;
    siftSeekHoverRatio = ratio;
    const targetMs = Math.round(ratio * state.durationMs);
    requestSiftSeekPreview(targetMs);
    renderSiftOverlays();
  });

  seek.addEventListener("pointerleave", () => {
    if (!siftSeekHoverActive) return;
    siftSeekHoverActive = false;
    siftLastPreviewSentMs = -1;
    window.clearTimeout(siftPreviewTimer);
    send("siftSeekPreview", -1);
    renderSiftOverlays();
  });
}

document.addEventListener("keydown", event => {
  if (event.code === "Escape" && siftFlagModalOpen) {
    event.preventDefault();
    event.stopPropagation();
    closeSiftFlagModal();
  }
}, true);

renderSiftOverlays();
