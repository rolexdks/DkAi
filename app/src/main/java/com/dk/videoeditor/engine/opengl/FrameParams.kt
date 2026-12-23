package com.dk.videoeditor.engine.opengl

import com.dk.videoeditor.model.ChromaKey
import com.dk.videoeditor.model.ColorGrade
import com.dk.videoeditor.model.CropRect
import com.dk.videoeditor.model.Curves
import com.dk.videoeditor.model.Mask
import com.dk.videoeditor.model.Project
import com.dk.videoeditor.model.Transform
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
) {
    companion object {
        val BLACK = FrameParams(visible = false)

        /** Builds params for [clip] at [relMs] (relative to clip start) on the timeline. */
        fun build(project: Project, clip: VideoClip, clipStartMs: Long, relMs: Long): FrameParams {
            val timelineMs = clipStartMs + relMs
            val (tr, op) = interpolate(clip.keyframes, clip.transform, clip.opacity, relMs)
            var grade = clip.grade
            val curveSets = ArrayList<Curves>(3)
            curveSets += clip.grade.curves
            if (clip.filterId != "none") {
                val f = FilterPresets.byId(clip.filterId).grade
                grade = grade.combine(f, clip.filterIntensity)
                if (!f.curves.isIdentity) curveSets += f.curves
            }
            project.adjustments.filter { timelineMs >= it.startMs && timelineMs < it.endMs }.forEach {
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
            )
        }
    }
}

fun interface FrameParamsProvider {
    /** @param relativeUs time since the first frame this shader instance received. */
    fun paramsAt(relativeUs: Long): FrameParams
}
