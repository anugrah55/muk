package io.github.anugrah55.muk

import org.junit.Assert.*
import org.junit.Test

class ImagePolicyTest {
    @Test fun noUnnecessaryImages() {
        assertFalse(ImagePolicy.wants("auto",false,false))
        assertTrue(ImagePolicy.wants("auto",true,false))
        assertTrue(ImagePolicy.wants("auto",false,true))
        assertTrue(ImagePolicy.wants("image",false,false))
        assertFalse(ImagePolicy.wants("text",true,true))
    }

    @Test fun orientationAndScaling() {
        assertEquals(473 to 1024,ImagePolicy.size(1080,2340))
        assertEquals(1024 to 473,ImagePolicy.size(2340,1080))
        assertEquals(340 to 720,ImagePolicy.size(340,720))
    }

    @Test fun secureFrameCheck() {
        val samples = IntArray(1600) { 0xFF000000.toInt() }
        assertTrue(ImagePolicy.black(samples))
        samples.fill(0xFF222222.toInt(),0,250)
        assertFalse(ImagePolicy.black(samples))
    }
}
