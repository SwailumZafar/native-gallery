@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.nativegallery.data

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect

internal class VideoColorPrivacyEffect(private val initial: VideoEditProject,private val live:VideoPreviewState?=null,private val hidePrivacy:Boolean=false) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): BaseGlShaderProgram = object : BaseGlShaderProgram(false, 1) {
        private val program = GlProgram(VERTEX, FRAGMENT)
        init { program.setBufferAttribute("aPosition", GlUtil.getNormalizedCoordinateBounds(), 4) }
        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            program.setFloatsUniform("uSize", floatArrayOf(inputWidth.toFloat(), inputHeight.toFloat()))
            return Size(inputWidth, inputHeight)
        }
        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            val latest=live?.project?:initial
            val project=if(hidePrivacy)latest.copy(privacy=emptyList())else latest
            program.use()
            program.setSamplerTexIdUniform("uTexture", inputTexId, 0)
            program.setFloatsUniform("uAdjust", floatArrayOf(project.brightness, project.contrast, project.saturation, project.warmth))
            program.setFloatUniform("uFilter", project.filter.ordinal.toFloat())
            program.setFloatUniform("uStrength", project.filterStrength)
            val time = presentationTimeUs / 1000
            for (index in 0..3) {
                val region = project.privacy.getOrNull(index)?.takeIf { time >= it.startMs && time < it.endMs }
                val rect = region?.rectAt(time)
                program.setFloatsUniform("uRegion$index", if (rect == null) floatArrayOf(-2f,-2f,-1f,-1f) else floatArrayOf(rect.left,1-rect.bottom,rect.right,1-rect.top))
                program.setFloatUniform("uMode$index", if (region?.mode == VideoPrivacyMode.Blur) 1f else 0f)
            }
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        }
        override fun release() { super.release(); program.delete() }
    }
    companion object {
        private const val VERTEX = """
            attribute vec4 aPosition;
            varying vec2 vTex;
            void main() { gl_Position=aPosition; vTex=aPosition.xy*0.5+0.5; }
        """
        private const val FRAGMENT = """
            precision mediump float;
            uniform sampler2D uTexture;
            uniform vec2 uSize;
            uniform vec4 uAdjust;
            uniform float uFilter;
            uniform float uStrength;
            uniform vec4 uRegion0; uniform float uMode0;
            uniform vec4 uRegion1; uniform float uMode1;
            uniform vec4 uRegion2; uniform float uMode2;
            uniform vec4 uRegion3; uniform float uMode3;
            varying vec2 vTex;
            bool inside(vec4 r) { return vTex.x>=r.x && vTex.x<=r.z && vTex.y>=r.y && vTex.y<=r.w; }
            vec3 privacy(vec4 r, float mode, vec3 color) {
                if(!inside(r)) return color;
                if(mode<0.5) return texture2D(uTexture,(floor(vTex*uSize/18.0)+0.5)*18.0/uSize).rgb;
                vec3 sum=vec3(0.0);
                for(int x=-2;x<=2;x++) for(int y=-2;y<=2;y++) sum+=texture2D(uTexture,clamp(vTex+vec2(float(x),float(y))*5.0/uSize,r.xy,r.zw)).rgb;
                return sum/25.0;
            }
            void main() {
                vec3 c=texture2D(uTexture,vTex).rgb;
                c=privacy(uRegion0,uMode0,c); c=privacy(uRegion1,uMode1,c); c=privacy(uRegion2,uMode2,c); c=privacy(uRegion3,uMode3,c);
                c=(c-0.5)*(1.0+uAdjust.y)+0.5+uAdjust.x*0.35;
                float l=dot(c,vec3(0.2126,0.7152,0.0722));
                c=mix(vec3(l),c,1.0+uAdjust.z);
                c+=vec3(uAdjust.w*0.12,0.0,-uAdjust.w*0.12);
                vec3 f=c;
                if(uFilter>0.5 && uFilter<1.5) f=mix(vec3(dot(c,vec3(0.3,0.59,0.11))),c,1.35)*1.08;
                else if(uFilter<2.5 && uFilter>1.5) f=vec3(dot(c,vec3(0.3,0.59,0.11)));
                else if(uFilter<3.5 && uFilter>2.5) f=c+vec3(0.09,0.025,-0.07);
                else if(uFilter<4.5 && uFilter>3.5) f=c+vec3(-0.06,0.02,0.09);
                else if(uFilter<5.5 && uFilter>4.5) f=vec3(dot(c,vec3(.393,.769,.189)),dot(c,vec3(.349,.686,.168)),dot(c,vec3(.272,.534,.131)));
                else if(uFilter>5.5) f=c*0.8+0.12;
                gl_FragColor=vec4(clamp(mix(c,f,uStrength),0.0,1.0),1.0);
            }
        """
    }
}
