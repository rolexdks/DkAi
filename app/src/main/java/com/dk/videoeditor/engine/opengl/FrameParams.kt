package com.dk.videoeditor.engine.opengl

import com.dk.videoeditor.model.ChromaKey
import com.dk.videoeditor.model.ColorGrade
import com.dk.videoeditor.model.CropRect
import com.dk.videoeditor.model.Curves
import com.dk.videoeditor.model.Mask
import com.dk.videoeditor.model.Project
import com.dk.videoeditor.model.Transform
import com.dk.videoeditor.model.TransitionType
import com.dk.videoeditor.model.VideoClip
import com.dk.videoeditor.model.VideoFx
import com.dk.videoeditor.model.interpolate

/** Everything the compositor shader needs for one frame. */
data class FrameParams(
    val transform: Transform = Transform(),
    val opacity: Float = 1f,
    val crop: CropRect = CropRect(),
    val mirror: Boolean = false,
    val grade: ColorGrade = ColorGrade(),
    val curves: List<Curves> = emptyList(),
    val fx: VideoFx = VideoFx.NONE,
    val fxIntensity: Float = 0f,
    val timeSec: Float = 0f,
    val mask: Mask = Mask(),
    val chroma: ChromaKey = ChromaKey(),
    val visible: Boolean = true,
    /** Active cut transition for this frame (null = none). */
    val transition: TransitionInfo? = null,
    /** Downloadable effects active at this frame, applied in order after the clip/transition. */
    val effects: List<ActiveFx> = emptyList(),
    /** Eye-contact warp (see FaceTracks.eyeWarp): 2 eyes x 12 floats in frame-width units, empty = off. */
    val eyes: List<Float> = emptyList(),
    /** Cinematic 3D LUT file (strip PNG, see LutLibrary) and its strength, null = none. */
    val lutPath: String? = null,
    val lutK: Float = 0f,
) {
    /** The same frame without any look (filter, colour grade, LUT, effects) - for the before / after compare. */
    fun original(): FrameParams = copy(grade = ColorGrade(), curves = emptyList(), fx = VideoFx.NONE, fxIntensity = 0f, effects = emptyList(), eyes = emptyList(), lutPath = null, lutK = 0f)

    companion object {
        val BLACK = FrameParams(visible = false)

        /** Params for main-track clip [idx] at [relMs], including the cut transition if one is active. */
        fun buildAt(project: Project, idx: Int, relMs: Long): FrameParams {
            val clips = project.clips
            val c = clips[idx]
            val base = build(project, c, project.clipStartMs(idx), relMs)
            val tr = transitionAt(project, idx, relMs) ?: return base
            return base.copy(transition = tr)
        }

        /** Effective transition length at the cut after clip [i] (clamped to both clips). */
        fun transitionLength(project: Project, i: Int): Long {
            val a = project.clips.getOrNull(i) ?: return 0
            val b = project.clips.getOrNull(i + 1) ?: return 0
            if (a.transition == TransitionType.NONE) return 0
            return minOf(a.transitionMs, a.durationMs, b.durationMs).coerceAtLeast(100)
        }

        /** All neighbour frames the transitions of [project] need: (uri, srcMs, w, h). */
        fun transitionFrames(project: Project): List<FrameRef> {
            val out = ArrayList<FrameRef>()
            for (i in 0 until project.clips.size - 1) {
                if (transitionLength(project, i) == 0L) continue
                val a = project.clips[i]
                val b = project.clips[i + 1]
                out += FrameRef(b.playUri, b.playClipStartMs(), b.width, b.height)
                out += FrameRef(a.playUri, lastFrameMs(a), a.width, a.height)
            }
            return out
        }

        private fun lastFrameMs(c: VideoClip): Long = (c.playClipEndMs() - 40).coerceAtLeast(c.playClipStartMs())

        fun transitionAt(project: Project, idx: Int, relMs: Long): TransitionInfo? {
            val clips = project.clips
            val c = clips[idx]
            // outgoing half (live = clip A, other = first frame of B)
            if (idx < clips.lastIndex) {
                val d = transitionLength(project, idx)
                if (d > 0 && relMs >= c.durationMs - d / 2) {
                    val b = clips[idx + 1]
                    val p = ((relMs - (c.durationMs - d / 2)).toFloat() / d).coerceIn(0f, 0.5f)
                    return TransitionInfo(
                        c.transition, c.transitionEasing.apply(p), liveIsFrom = true,
                        other = FrameRef(b.playUri, b.playClipStartMs(), b.width, b.height),
                        otherParams = build(project, b, project.clipStartMs(idx + 1), 0),
                    )
                }
            }
            // incoming half (live = clip B, other = last frame of A)
            if (idx > 0) {
                val d = transitionLength(project, idx - 1)
                if (d > 0 && relMs < d / 2) {
                    val a = clips[idx - 1]
                    val p = (0.5f + relMs.toFloat() / d).coerceIn(0.5f, 1f)
                    return TransitionInfo(
                        a.transition, a.transitionEasing.apply(p), liveIsFrom = false,
                        other = FrameRef(a.playUri, lastFrameMs(a), a.width, a.height),
                        otherParams = build(project, a, project.clipStartMs(idx - 1), a.durationMs - 1),
                    )
                }
            }
            return null
        }

        /** Builds params for [clip] at [relMs] (relative to clip start) on the timeline. */
        fun build(project: Project, clip: VideoClip, clipStartMs: Long, relMs: Long): FrameParams {
            val timelineMs = clipStartMs + relMs
            val (tr0, op0) = interpolate(clip.keyframes, clip.transform, clip.opacity, relMs)
            val (tr, op) = com.dk.videoeditor.model.ClipAnimator.apply(clip.anim, tr0, op0, relMs, clip.durationMs)
            var grade = clip.grade
            clip.autoGrade?.let { if (clip.autoK > 0.001f) grade = grade.combine(it, clip.autoK.coerceIn(0f, 1f)) }
            val curveSets = ArrayList<Curves>(3)
            curveSets += clip.grade.curves
            if (clip.filterId != "none") {
                val f = FilterPresets.byId(clip.filterId).grade
                grade = grade.combine(LookGain.look(f, clip.filterIntensity))
                if (!f.curves.isIdentity) curveSets += f.curves
            }
            var fxs: ArrayList<ActiveFx>? = null
            project.adjustments.filter { timelineMs >= it.startMs && timelineMs < it.endMs }.sortedBy { it.lane }.forEach {
                val id = it.effectId
                if (id != null) {
                    if (fxs == null) fxs = ArrayList(2)
                    val local = timelineMs - it.startMs
                    var maskIdx = -1
                    if (it.maskDir != null && it.maskCount > 0) {
                        val i = ((timelineMs - it.maskStartMs) * it.maskFps / 1000f).toInt()
                        if (i >= -1 && i <= it.maskCount) maskIdx = i.coerceIn(0, it.maskCount - 1)
                    }
                    fxs!!.add(ActiveFx(
                        id, it.intensity.coerceIn(0f, 1f), local / 1000f * it.speed,
                        (local.toFloat() / it.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f),
                        if (maskIdx >= 0) it.maskDir else null, maskIdx,
                        it.area, it.opacity.coerceIn(0f, 1f),
                    ))
                    return@forEach
                }
                grade = grade.combine(it.grade)
                if (!it.grade.curves.isIdentity) curveSets += it.grade.curves
            }
            return FrameParams(
                transform = tr,
                opacity = op,
                crop = clip.crop,
                mirror = clip.mirror,
                grade = grade,
                curves = curveSets.filter { !it.isIdentity },
                fx = clip.fx,
                fxIntensity = clip.fxIntensity,
                timeSec = relMs / 1000f,
                mask = clip.mask,
                chroma = clip.chroma,
                effects = fxs ?: emptyList(),
                eyes = if (clip.eyeContact > 0.001f && clip.faceTrackPath != null)
                    com.dk.videoeditor.engine.face.FaceTracks.eyeWarp(com.dk.videoeditor.engine.face.FaceTracks.get(clip.faceTrackPath), clip.sourceTimeAt(relMs), clip.eyeContact)
                else emptyList(),
                lutPath = clip.lutPath?.takeIf { clip.lutId != null && clip.lutIntensity > 0.001f },
                lutK = clip.lutIntensity.coerceIn(0f, 1f),
            )
        }
    }
}

/** One downloadable effect pass. [maskDir]/[maskIndex] point at the body mask for this frame (null = none). */
data class ActiveFx(
    val id: String,
    val k: Float,
    val timeSec: Float,
    val progress: Float,
    val maskDir: String?,
    val maskIndex: Int,
    /** 0 = whole frame, 1 = background only, 2 = body only. */
    val area: Int = 0,
    val mix: Float = 1f,
)

/** A single source frame (used as the frozen side of a transition). */
data class FrameRef(val uri: String, val srcMs: Long, val width: Int, val height: Int) {
    val key: String get() = "$uri@$srcMs"
}

/** Transition state for one frame. [progress] is the eased 0..1 animation progress (the cut itself is at linear time 0.5). */
data class TransitionInfo(
    val type: TransitionType,
    val progress: Float,
    val liveIsFrom: Boolean,
    val other: FrameRef,
    val otherParams: FrameParams,
)

fun interface FrameParamsProvider {
    /** @param relativeUs time since the first frame this shader instance received. */
    fun paramsAt(relativeUs: Long): FrameParams
}
