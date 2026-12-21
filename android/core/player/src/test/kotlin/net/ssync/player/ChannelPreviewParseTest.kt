package net.ssync.player

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelPreviewParseTest {
    @Test fun rows_follow_the_fields_and_start_after_base_s() {
        val body = """{"success":true,"count":12,"hours":5.5,"blurb":"a mix","art":[],"base_s":"1000",
            "fields":["start","end","type","id","detail_id","title","subtitle","art","premiere","wide"],
            "programs":[[0,1800,"episode","5",1,"Seinfeld","S1 E1","/a.jpg",0,null],
                        [1800,7200,"movie","7",7,"Se7en","",null,0,null]]}"""
        val p = parseChannelPreview(Json.parseToJsonElement(body).jsonObject)
        assertEquals(12, p.count)
        assertEquals(5.5, p.hours, 0.0)
        assertEquals(2, p.programs.size)
        assertEquals(1000L, p.programs[0].startSec)
        assertEquals(2800L, p.programs[1].startSec)
        assertEquals("S1 E1", p.programs[0].subtitle)
        assertEquals(null, p.programs[1].subtitle)
        assertEquals("movie", p.programs[1].type)
    }

    @Test fun an_empty_channel_answers_no_programs() {
        val body = """{"success":true,"count":0,"hours":0,"blurb":"","programs":[],"base_s":"5","art":[]}"""
        assertEquals(0, parseChannelPreview(Json.parseToJsonElement(body).jsonObject).programs.size)
    }
}
