package com.nuvio.app.features.livetv.record

import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.livetv_rec_hevc_doc_format
import nuvio.composeapp.generated.resources.livetv_rec_hevc_doc_folder_not_ready
import nuvio.composeapp.generated.resources.livetv_rec_hevc_doc_ios_unavailable
import nuvio.composeapp.generated.resources.livetv_rec_hevc_doc_location
import nuvio.composeapp.generated.resources.livetv_rec_hevc_doc_no_verified_space
import nuvio.composeapp.generated.resources.livetv_rec_hevc_doc_not_smaller
import nuvio.composeapp.generated.resources.livetv_rec_hevc_doc_reconnect
import nuvio.composeapp.generated.resources.livetv_rec_hevc_doc_space_changed
import nuvio.composeapp.generated.resources.livetv_rec_hevc_fail_dest_exists
import nuvio.composeapp.generated.resources.livetv_rec_hevc_fail_dest_unreservable
import nuvio.composeapp.generated.resources.livetv_rec_hevc_fail_output_cleanup
import nuvio.composeapp.generated.resources.livetv_rec_hevc_fail_recording_unavailable
import nuvio.composeapp.generated.resources.livetv_rec_hevc_fail_separate
import nuvio.composeapp.generated.resources.livetv_rec_hevc_skip_android10
import nuvio.composeapp.generated.resources.livetv_rec_hevc_skip_changed
import nuvio.composeapp.generated.resources.livetv_rec_hevc_skip_low_bitrate
import nuvio.composeapp.generated.resources.livetv_rec_hevc_skip_no_encoder
import nuvio.composeapp.generated.resources.livetv_rec_hevc_skip_no_space
import nuvio.composeapp.generated.resources.livetv_rec_hevc_skip_not_smaller
import nuvio.composeapp.generated.resources.livetv_rec_hevc_skip_resolution
import nuvio.composeapp.generated.resources.livetv_rec_hevc_skip_unsupported
import nuvio.composeapp.generated.resources.livetv_rec_hevc_skip_unverified
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_aac_clock
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_aac_format
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_aac_framing
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_aac_timing
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_already_hevc
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_audio
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_avc_header
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_avc_samples
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_discontinuous
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_duration
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_empty_track
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_encrypted_sample
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_encrypted_tracks
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_extra_tracks
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_frame_rate
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_hdr
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_interlaced_hdr
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_media_unreadable
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_no_media_type
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_no_video_track
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_resolution_rotation
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_sei
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_sei_captions
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_sei_incomplete
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_track_layout
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_tracks_changed
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_video_format
import nuvio.composeapp.generated.resources.livetv_rec_hevc_unsupported_video_format_changed
import nuvio.composeapp.generated.resources.livetv_rec_hevc_verify_audio
import nuvio.composeapp.generated.resources.livetv_rec_hevc_verify_export
import nuvio.composeapp.generated.resources.livetv_rec_hevc_verify_missing_audio
import nuvio.composeapp.generated.resources.livetv_rec_hevc_verify_tracks
import nuvio.composeapp.generated.resources.livetv_rec_hevc_verify_video
import nuvio.composeapp.generated.resources.livetv_rec_optimization_not_enough_space
import nuvio.composeapp.generated.resources.livetv_rec_optimization_not_ready
import org.jetbrains.compose.resources.StringResource

/**
 * Stable reason codes for why a recording conversion was skipped or failed. The code (the
 * enum name) is what travels through [HevcConversionResult.Skipped.reason],
 * [AndroidHevcOptimizer.unavailableReason] and the stored [RecordingOptimizationState.reasonCode];
 * the display text is resolved from resources at the place that shows it, so the stored form
 * never freezes in one language. The stored state keeps only the code, so no language is frozen
 * into the on-disk state; unknown codes display as-is.
 */
internal enum class HevcSkipReason(val resource: StringResource) {
    ANDROID10(Res.string.livetv_rec_hevc_skip_android10),
    NO_ENCODER(Res.string.livetv_rec_hevc_skip_no_encoder),
    LOW_BITRATE(Res.string.livetv_rec_hevc_skip_low_bitrate),
    RESOLUTION(Res.string.livetv_rec_hevc_skip_resolution),
    NO_SPACE(Res.string.livetv_rec_hevc_skip_no_space),
    UNVERIFIED(Res.string.livetv_rec_hevc_skip_unverified),
    CHANGED(Res.string.livetv_rec_hevc_skip_changed),
    NOT_SMALLER(Res.string.livetv_rec_hevc_skip_not_smaller),
    UNSUPPORTED(Res.string.livetv_rec_hevc_skip_unsupported),
    EXPORT_UNVERIFIED(Res.string.livetv_rec_hevc_verify_export),
    VIDEO_NOT_PRESERVED(Res.string.livetv_rec_hevc_verify_video),
    TRACKS_CHANGED(Res.string.livetv_rec_hevc_verify_tracks),
    MISSING_AUDIO(Res.string.livetv_rec_hevc_verify_missing_audio),
    AUDIO_NOT_PRESERVED(Res.string.livetv_rec_hevc_verify_audio),
    ENCRYPTED_TRACKS(Res.string.livetv_rec_hevc_unsupported_encrypted_tracks),
    NO_MEDIA_TYPE(Res.string.livetv_rec_hevc_unsupported_no_media_type),
    AAC_FRAMING(Res.string.livetv_rec_hevc_unsupported_aac_framing),
    AAC_CLOCK(Res.string.livetv_rec_hevc_unsupported_aac_clock),
    AAC_FORMAT(Res.string.livetv_rec_hevc_unsupported_aac_format),
    ALREADY_HEVC(Res.string.livetv_rec_hevc_unsupported_already_hevc),
    VIDEO_FORMAT(Res.string.livetv_rec_hevc_unsupported_video_format),
    RESOLUTION_ROTATION(Res.string.livetv_rec_hevc_unsupported_resolution_rotation),
    HDR_KEPT(Res.string.livetv_rec_hevc_unsupported_hdr),
    EXTRA_TRACKS(Res.string.livetv_rec_hevc_unsupported_extra_tracks),
    NO_VIDEO_TRACK(Res.string.livetv_rec_hevc_unsupported_no_video_track),
    ENCRYPTED_SAMPLE(Res.string.livetv_rec_hevc_unsupported_encrypted_sample),
    MEDIA_UNREADABLE(Res.string.livetv_rec_hevc_unsupported_media_unreadable),
    TRACKS_CHANGED_READING(Res.string.livetv_rec_hevc_unsupported_tracks_changed),
    DURATION_UNMEASURABLE(Res.string.livetv_rec_hevc_unsupported_duration),
    AUDIO_UNVERIFIABLE(Res.string.livetv_rec_hevc_unsupported_audio),
    AAC_TIMING(Res.string.livetv_rec_hevc_unsupported_aac_timing),
    DISCONTINUOUS_TIMESTAMPS(Res.string.livetv_rec_hevc_unsupported_discontinuous),
    EMPTY_TRACK(Res.string.livetv_rec_hevc_unsupported_empty_track),
    FRAME_RATE(Res.string.livetv_rec_hevc_unsupported_frame_rate),
    AVC_HEADER(Res.string.livetv_rec_hevc_unsupported_avc_header),
    INTERLACED_HDR(Res.string.livetv_rec_hevc_unsupported_interlaced_hdr),
    AVC_SAMPLE_HEADERS(Res.string.livetv_rec_hevc_unsupported_avc_samples),
    VIDEO_FORMAT_CHANGED(Res.string.livetv_rec_hevc_unsupported_video_format_changed),
    SEI_UNPRESERVABLE(Res.string.livetv_rec_hevc_unsupported_sei),
    SEI_INCOMPLETE(Res.string.livetv_rec_hevc_unsupported_sei_incomplete),
    SEI_CAPTIONS_HDR(Res.string.livetv_rec_hevc_unsupported_sei_captions),
    TRACK_LAYOUT(Res.string.livetv_rec_hevc_unsupported_track_layout),
    SEPARATE(Res.string.livetv_rec_hevc_fail_separate),
    RECORDING_UNAVAILABLE(Res.string.livetv_rec_hevc_fail_recording_unavailable),
    DEST_EXISTS(Res.string.livetv_rec_hevc_fail_dest_exists),
    DEST_UNRESERVABLE(Res.string.livetv_rec_hevc_fail_dest_unreservable),
    OUTPUT_CLEANUP_FAILED(Res.string.livetv_rec_hevc_fail_output_cleanup),
    NOT_ENOUGH_SPACE(Res.string.livetv_rec_optimization_not_enough_space),
    DOCUMENT_LOCATION_INCOMPLETE(Res.string.livetv_rec_hevc_doc_location),
    NOT_READY(Res.string.livetv_rec_optimization_not_ready),
    NO_VERIFIED_SPACE(Res.string.livetv_rec_hevc_doc_no_verified_space),
    RECONNECT_FOLDER(Res.string.livetv_rec_hevc_doc_reconnect),
    FOLDER_NOT_READY(Res.string.livetv_rec_hevc_doc_folder_not_ready),
    FORMAT_UNSAFE(Res.string.livetv_rec_hevc_doc_format),
    SPACE_CHANGED(Res.string.livetv_rec_hevc_doc_space_changed),
    NOT_SMALLER_VERIFIED(Res.string.livetv_rec_hevc_doc_not_smaller),
    IOS_UNAVAILABLE(Res.string.livetv_rec_hevc_doc_ios_unavailable);

    companion object {
        fun fromCode(code: String?): HevcSkipReason? =
            code?.let { runCatching { valueOf(it) }.getOrNull() }
    }
}

/** Resolve a stored skip-reason code to its resource; null for unknown codes. */
internal fun hevcSkipReasonResource(code: String?): StringResource? =
    code?.let { HevcSkipReason.fromCode(it)?.resource }
