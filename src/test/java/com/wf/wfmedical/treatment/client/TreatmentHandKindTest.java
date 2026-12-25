package com.wf.wfmedical.treatment.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.wf.wfmedical.substance.SubstanceContent;
import com.wf.wfmedical.treatment.TreatmentContent;
import com.wf.wflib.platform.ids.Ids;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TreatmentHandKindTest {

    private static Stream<ResourceLocation> items() {
        return Stream.concat(TreatmentContent.ITEMS.stream(), SubstanceContent.ITEMS.stream()).map(e -> e.getId());
    }

    @Test
    void everyRegisteredItemHasAClip() {
        items().forEach(id -> assertNotNull(TreatmentHandKind.of(id), id.toString()));
    }

    @Test
    void foreignItemsStayVanilla() {
        assertNull(TreatmentHandKind.of(Ids.of("minecraft", "bandage")));
    }

    @Test
    void everyClipTrackPosesANodeOfItsModels() throws IOException {
        for (ResourceLocation id : items().toList()) {
            TreatmentHandKind kind = TreatmentHandKind.of(id);
            Set<String> nodes = nodes(id.getPath());
            if (kind == TreatmentHandKind.BANDAGE) {
                nodes.addAll(nodes("bandage_wrap"));
            }
            for (String track : tracks(kind)) {
                assertTrue(nodes.contains(track), id + ": no node " + track);
            }
        }
        assertEquals(Set.of(), tracks(TreatmentHandKind.RESUSCITATE));
    }

    /** Prop tracks; every track checked against the frame count. */
    private static Set<String> tracks(TreatmentHandKind kind) throws IOException {
        JsonObject json = JsonParser.parseString(new String(read(kind.clip), StandardCharsets.UTF_8)).getAsJsonObject();
        int frames = json.get("frames").getAsInt();
        Set<String> tracks = new HashSet<>();
        for (String key : json.keySet()) {
            if (json.get(key).isJsonArray()) {
                assertEquals(frames, json.getAsJsonArray(key).size(), kind + " " + key);
                tracks.add(key);
            }
        }
        assertTrue(tracks.removeAll(Set.of("right", "left", "cam")), kind.toString());
        return tracks;
    }

    private static Set<String> nodes(String model) throws IOException {
        ByteBuffer glb = ByteBuffer.wrap(read(TreatmentHandKind.model(model))).order(ByteOrder.LITTLE_ENDIAN);
        byte[] text = new byte[glb.getInt(12)];
        glb.get(20, text);
        Set<String> nodes = new HashSet<>();
        JsonParser.parseString(new String(text, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("nodes")
                .forEach(n -> nodes.add(n.getAsJsonObject().get("name").getAsString()));
        return nodes;
    }

    private static byte[] read(ResourceLocation id) throws IOException {
        String path = "/assets/" + id.getNamespace() + "/" + id.getPath();
        try (InputStream in = TreatmentHandKindTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            return in.readAllBytes();
        }
    }
}
