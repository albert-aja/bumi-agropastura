package com.bumi.agropastura.commerce.dispatch;

import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.TestPhotos;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@TestPropertySource(properties = "bumi.attachments.dir=target/test-attachments")
class HandoverReceiptApiTest extends DispatchApiFixture {

    private static final byte[] PHOTO = TestPhotos.jpeg();

    UUID signature = UUID.randomUUID();
    UUID photo = UUID.randomUUID();
    JsonNode note;
    String lineId;

    @BeforeEach
    void setUp() throws Exception {
        fixtures();
        note = note(checkedSheet(order("sale", "confirmed"), lotLine(lot("L-1", 100), 100)));
        lineId = note.get("lines").get(0).get("id").asText();
    }

    /** A receipt body; {@code null} arguments are sent as JSON null. */
    private String body(UUID id, Object photoId, String reason, Object signatureId, String lines) {
        return """
                {"id":"%s","deliveryNoteId":"%s","receivedAt":"2027-01-02T10:00:00+07:00","receiverName":"Pak Rudi",
                 "signatureClientId":%s,"photoClientId":%s,"noPhotoReason":%s,"lines":[%s]}
                """.formatted(id, note.get("id").asText(), quoted(signatureId), quoted(photoId), quoted(reason), lines);
    }

    private static String quoted(Object value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private String line(String sheetLine, String accepted, String rejected, String reason) {
        return "{\"sheetLineId\":\"%s\",\"acceptedQty\":%s,\"rejectedQty\":%s,\"rejectReason\":%s}"
                .formatted(sheetLine, accepted, rejected, quoted(reason));
    }

    private String allAccepted() {
        return line(lineId, "100", "0", null);
    }

    private UUID receive(String body) throws Exception {
        return UUID.fromString(read(send(clerk, "/handover-receipts", body).andExpect(status().isCreated()))
                .get("id").asText());
    }

    private String attachmentBase() {
        return "/api/v1/farms/" + farmId + "/attachments";
    }

    private org.springframework.test.web.servlet.ResultActions init(UUID clientId, UUID receipt) throws Exception {
        return mvc.perform(post(attachmentBase() + "/init").with(jwt().jwt(j -> j.subject(clerk.toString())))
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"clientId":"%s","subjectType":"handover_receipt","subjectId":"%s","fileName":"a.jpg",
                         "contentType":"image/jpeg","byteSize":%d,"sha256":"%s"}
                        """.formatted(clientId, receipt, PHOTO.length, IdempotencyService.sha256Hex(PHOTO))));
    }

    private void upload(UUID clientId, UUID receipt) throws Exception {
        String url = attachmentBase() + "/" + read(init(clientId, receipt).andExpect(status().isOk())).get("id").asText();
        mvc.perform(put(url + "/chunks?offset=0").with(jwt().jwt(j -> j.subject(clerk.toString())))
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(PHOTO)).andExpect(status().isOk());
        mvc.perform(post(url + "/complete").with(jwt().jwt(j -> j.subject(clerk.toString()))))
                .andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultActions initAs(UUID user, UUID clientId, UUID receipt, byte[] file)
            throws Exception {
        return mvc.perform(post(attachmentBase() + "/init").with(jwt().jwt(j -> j.subject(user.toString())))
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"clientId":"%s","subjectType":"handover_receipt","subjectId":"%s","fileName":"b.jpg",
                         "contentType":"image/jpeg","byteSize":%d,"sha256":"%s"}
                        """.formatted(clientId, receipt, file.length, IdempotencyService.sha256Hex(file))));
    }

    @Test
    void stalledUpload_canBeSuppliedAgainByAnotherUserWithAnotherFile() throws Exception {
        UUID receipt = receive(body(UUID.randomUUID(), null, "camera broke", signature, allAccepted()));
        // the first device announced a file and never sent it
        initAs(clerk, signature, receipt, new byte[]{1, 2, 3}).andExpect(status().isOk());

        String url = attachmentBase() + "/" + read(initAs(manager, signature, receipt, PHOTO)
                .andExpect(status().isOk()).andExpect(jsonPath("$.receivedBytes").value(0))).get("id").asText();
        mvc.perform(put(url + "/chunks?offset=0").with(jwt().jwt(j -> j.subject(manager.toString())))
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(PHOTO)).andExpect(status().isOk());
        mvc.perform(post(url + "/complete").with(jwt().jwt(j -> j.subject(manager.toString()))))
                .andExpect(status().isOk());
        call(clerk, "/handover-receipts").andExpect(jsonPath("$[0].proofStatus").value("complete"))
                .andExpect(jsonPath("$[0].signatureClientId").value(signature.toString()));
    }

    @Test
    void anArrivedFile_isNeverReplaced() throws Exception {
        UUID receipt = receive(body(UUID.randomUUID(), null, "camera broke", signature, allAccepted()));
        upload(signature, receipt);

        initAs(manager, signature, receipt, new byte[]{1, 2, 3}).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("complete"));
        assertThat(jdbc.queryForObject("select sha256 from attachments where farm_id = ? and client_id = ?",
                String.class, farmId, signature)).isEqualTo(IdempotencyService.sha256Hex(PHOTO));
    }

    @Test
    void missingPhoto_canBeReplacedByAReason() throws Exception {
        UUID id = UUID.randomUUID();
        String original = body(id, photo, null, signature, allAccepted());
        receive(original);
        upload(signature, id);
        String path = "/handover-receipts/" + id + "/no-photo";

        send(clerk, path, "{\"reason\":\" \"}").andExpect(status().isBadRequest());
        send(clerk, path, "{\"reason\":\"phone was lost\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.proofStatus").value("complete"))
                .andExpect(jsonPath("$.noPhotoReason").value("phone was lost"))
                .andExpect(jsonPath("$.lines[0].acceptedQty").value(100.0));
        send(clerk, path, "{\"reason\":\"phone was lost\"}").andExpect(status().isOk());
        send(clerk, path, "{\"reason\":\"other\"}").andExpect(status().isConflict());
        // the phone that recorded it may still resend the receipt
        send(clerk, "/handover-receipts", original).andExpect(status().isCreated());
    }

    @Test
    void reason_isRefusedOnceThePhotoArrived() throws Exception {
        UUID receipt = receive(body(UUID.randomUUID(), photo, null, signature, allAccepted()));
        upload(photo, receipt);
        send(clerk, "/handover-receipts/" + receipt + "/no-photo", "{\"reason\":\"x\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PHOTO_NOT_MISSING"));
    }

    @Test
    void receipt_needsPhotoOrReason_andSignatureId() throws Exception {
        send(clerk, "/handover-receipts", body(UUID.randomUUID(), null, null, signature, allAccepted()))
                .andExpect(status().isBadRequest());
        send(clerk, "/handover-receipts", body(UUID.randomUUID(), null, "  ", signature, allAccepted()))
                .andExpect(status().isBadRequest());
        send(clerk, "/handover-receipts", body(UUID.randomUUID(), photo, null, null, allAccepted()))
                .andExpect(status().isBadRequest());
        send(clerk, "/handover-receipts", body(UUID.randomUUID(), photo, "camera broke", signature, allAccepted()))
                .andExpect(status().isBadRequest());
        send(clerk, "/handover-receipts", body(UUID.randomUUID(), signature, null, signature, allAccepted()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void everySheetLineMustBeAnswered_andRejectsNeedReason() throws Exception {
        send(clerk, "/handover-receipts", body(UUID.randomUUID(), photo, null, signature,
                line(UUID.randomUUID().toString(), "100", "0", null))).andExpect(status().isBadRequest());
        send(clerk, "/handover-receipts", body(UUID.randomUUID(), photo, null, signature,
                allAccepted() + "," + allAccepted())).andExpect(status().isBadRequest());
        send(clerk, "/handover-receipts", body(UUID.randomUUID(), photo, null, signature,
                line(lineId, "90", "10", null))).andExpect(status().isBadRequest());
    }

    @Test
    void difference_isSignedWhenRejectedRecorded() throws Exception {
        send(clerk, "/handover-receipts", body(UUID.randomUUID(), photo, null, signature,
                line(lineId, "90", "4", "damaged")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.receiptNo").value(org.hamcrest.Matchers.startsWith("HR-")))
                .andExpect(jsonPath("$.lines[0].sentQty").value(100.0))
                .andExpect(jsonPath("$.lines[0].differenceQty").value(-6.0));
    }

    @Test
    void difference_isPositiveWhenMoreArrived() throws Exception {
        send(clerk, "/handover-receipts", body(UUID.randomUUID(), photo, null, signature, line(lineId, "103", "0", null)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.lines[0].differenceQty").value(3.0));
    }

    @Test
    void difference_isNullWhenRejectedNotRecorded() throws Exception {
        JsonNode receipt = read(send(clerk, "/handover-receipts",
                body(UUID.randomUUID(), photo, null, signature, line(lineId, "90", "null", null)))
                .andExpect(status().isCreated()));
        assertThat(receipt.get("lines").get(0).get("rejectedQty").isNull()).isTrue();
        assertThat(receipt.get("lines").get(0).get("differenceQty").isNull()).isTrue();
        assertThat(receipt.get("receivedWeightKg").isNull()).isTrue();
    }

    @Test
    void proofStatus_waitsUntilSignatureAndPhotoComplete() throws Exception {
        UUID receipt = receive(body(UUID.randomUUID(), photo, null, signature, allAccepted()));
        call(clerk, "/handover-receipts").andExpect(jsonPath("$[0].proofStatus").value("waiting_upload"));
        upload(signature, receipt);
        call(clerk, "/handover-receipts").andExpect(jsonPath("$[0].proofStatus").value("waiting_upload"))
                .andExpect(jsonPath("$[0].signature.id").exists());
        upload(photo, receipt);
        call(clerk, "/handover-receipts").andExpect(jsonPath("$[0].proofStatus").value("complete"))
                .andExpect(jsonPath("$[0].photo.id").exists());
    }

    @Test
    void noPhotoReason_isCompleteOnceSignatureArrives() throws Exception {
        UUID receipt = receive(body(UUID.randomUUID(), null, "no camera", signature, allAccepted()));
        upload(signature, receipt);
        call(clerk, "/handover-receipts").andExpect(jsonPath("$[0].proofStatus").value("complete"))
                .andExpect(jsonPath("$[0].noPhotoReason").value("no camera"));
    }

    @Test
    void unpromisedClientId_cannotBeAttached() throws Exception {
        UUID receipt = receive(body(UUID.randomUUID(), null, "no camera", signature, allAccepted()));
        init(UUID.randomUUID(), receipt).andExpect(status().isConflict());
        init(signature, receipt).andExpect(status().isOk());
    }

    @Test
    void secondReceipt_returns409_butSameRetryReturnsTheFirst() throws Exception {
        UUID id = UUID.randomUUID();
        String body = body(id, photo, null, signature, allAccepted());
        receive(body);
        assertThat(receive(body)).isEqualTo(id);
        send(clerk, "/handover-receipts", body(id, photo, null, signature, line(lineId, "90", "10", "damaged")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_HANDED_OVER"));
        send(clerk, "/handover-receipts", body(UUID.randomUUID(), photo, null, signature, allAccepted()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ALREADY_HANDED_OVER"));
        call(clerk, "/delivery-notes").andExpect(jsonPath("$[0].handedOver").value(true));
    }

    @Test
    void correctedNote_usesCurrentRevision() throws Exception {
        String current = read(send(clerk, "/delivery-notes/" + note.get("id").asText() + "/correct", """
                {"vehiclePlate":"BM 2 BB","driverName":"Sari"}""").andExpect(status().isCreated())).get("id").asText();
        send(clerk, "/handover-receipts", body(UUID.randomUUID(), photo, null, signature, allAccepted()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.deliveryNoteId").value(current));
    }

    @Test
    void workerWithoutCommerceScope_cannotReceiveOrUpload() throws Exception {
        UUID receipt = receive(body(UUID.randomUUID(), photo, null, signature, allAccepted()));
        send(noScope, "/handover-receipts", body(UUID.randomUUID(), photo, null, signature, allAccepted()))
                .andExpect(status().isForbidden());
        clerk = noScope;
        init(signature, receipt).andExpect(status().isForbidden());
    }
}
