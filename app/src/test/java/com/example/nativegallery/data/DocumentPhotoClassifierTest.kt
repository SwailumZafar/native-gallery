package com.example.nativegallery.data

import com.example.nativegallery.model.MediaItem
import com.example.nativegallery.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentPhotoClassifierTest {
    @Test
    fun receiptTextIsClassifiedAsBillOrReceipt() {
        val result = classifyDocumentPhoto(
            text = "Store receipt Invoice 103 Subtotal 18.00 Tax 2.00 Total 20.00 Paid",
            lineCount = 7,
            blockCount = 2
        )

        assertEquals(DocumentPhotoCategory.BillsReceipts, result?.category)
    }

    @Test
    fun menuTextIsClassifiedAsMenu() {
        val result = classifyDocumentPhoto(
            text = "Dinner Menu Starters Soup 8 Main course Chicken 20 Dessert Cake 7 Beverages",
            lineCount = 8,
            blockCount = 2
        )

        assertEquals(DocumentPhotoCategory.Menus, result?.category)
    }

    @Test
    fun applicationAndLetterTextIsClassifiedTogether() {
        val result = classifyDocumentPhoto(
            text = "Application form Applicant name Address Telephone Date of birth Signature",
            lineCount = 7,
            blockCount = 1
        )

        assertEquals(DocumentPhotoCategory.FormsLetters, result?.category)
    }

    @Test
    fun transcriptAndNotesTextIsClassifiedTogether() {
        val result = classifyDocumentPhoto(
            text = "Academic transcript Course Semester Grade Class Assignment Notes",
            lineCount = 6,
            blockCount = 2
        )

        assertEquals(DocumentPhotoCategory.NotesTranscripts, result?.category)
    }

    @Test
    fun textHeavyPhotoWithoutKeywordsStillAppearsAsOther() {
        val result = classifyDocumentPhoto(
            text = "This page contains several readable sentences arranged across many lines of text for later reference. Each paragraph explains a separate topic with enough detail to resemble a photographed page. The information continues with dates, names, numbered points, and a closing summary for the reader.",
            lineCount = 9,
            blockCount = 3
        )

        assertEquals(DocumentPhotoCategory.Other, result?.category)
        assertTrue(result?.recognizedText?.isNotBlank() == true)
    }

    @Test
    fun shortSignOrCaptionIsNotTreatedAsDocument() {
        val result = classifyDocumentPhoto(
            text = "Parking entrance only",
            lineCount = 2,
            blockCount = 1
        )

        assertNull(result)
    }

    @Test
    fun socialMediaChromeIsNotTreatedAsDocument() {
        val result = classifyDocumentPhoto(
            text = "Most relevant Follow this account 5.8k likes Reply Write a comment Join the conversation",
            lineCount = 10,
            blockCount = 3
        )

        assertNull(result)
    }

    @Test
    fun aSingleSocialUiSignalRejectsOtherwiseTextHeavyScreenshot() {
        val result = classifyDocumentPhoto(
            text = "Follow A long caption explains a trip, lists several places, describes the weather, thanks friends, and continues with enough prose to look structurally like a page when OCR reads the screenshot.",
            lineCount = 9,
            blockCount = 3
        )

        assertNull(result)
    }

    @Test
    fun oneIncidentalCategoryWordDoesNotMakeAPhotoADocument() {
        val result = classifyDocumentPhoto(
            text = "Device manager settings display adapters network adapters address and system information",
            lineCount = 8,
            blockCount = 2
        )

        assertNull(result)
    }

    @Test
    fun severalLinesOfIncidentalSceneTextAreNotTreatedAsDocument() {
        val result = classifyDocumentPhoto(
            text = "Central station Platform four Next train 18:20 Please stand behind the line",
            lineCount = 6,
            blockCount = 4
        )

        assertNull(result)
    }

    @Test
    fun smallAndExtremeAspectImagesSkipOcrPrefilter() {
        assertFalse(isDocumentPhotoAnalysisCandidate(mediaItem(width = 240, height = 240)))
        assertFalse(isDocumentPhotoAnalysisCandidate(mediaItem(width = 4000, height = 600)))
        assertTrue(isDocumentPhotoAnalysisCandidate(mediaItem(width = 1080, height = 1440)))
    }

    @Test
    fun classifierUpgradeCanReuseUnchangedMediaFingerprint() {
        assertTrue(
            hasSameDocumentPhotoSource(
                storedFingerprint = "2|42|content://media/42|100|2048|1080|1440|image/jpeg",
                expectedFingerprint = "3|42|content://media/42|100|2048|1080|1440|image/jpeg"
            )
        )
        assertFalse(
            hasSameDocumentPhotoSource(
                storedFingerprint = "2|42|content://media/42|100|2048|1080|1440|image/jpeg",
                expectedFingerprint = "3|42|content://media/42|101|2048|1080|1440|image/jpeg"
            )
        )
    }

    @Test
    fun shortReceiptsPrescriptionsAndSyllabusNotesAreClassifiedAccurately() {
        val shortBill = classifyDocumentPhoto(
            text = "Coffee Corner\nGST No 27ABCDE\nGrand Total INR 420 Paid UPI",
            lineCount = 3,
            blockCount = 1
        )
        assertEquals(DocumentPhotoCategory.BillsReceipts, shortBill?.category)

        val rx = classifyDocumentPhoto(
            text = "City Clinic\nPatient: Sara\nPrescription Dr. Khan\nDiagnosis: Seasonal",
            lineCount = 4,
            blockCount = 2
        )
        assertEquals(DocumentPhotoCategory.Medical, rx?.category)

        val study = classifyDocumentPhoto(
            text = "Physics Syllabus\nChapter 4 Equations\nHomework Exercise 2\nMarks 25",
            lineCount = 4,
            blockCount = 2
        )
        assertEquals(DocumentPhotoCategory.NotesTranscripts, study?.category)
    }

    @Test fun specificDocumentEvidenceWinsOverSharedPriceAndAccountWords() {
        val cases = listOf(
            "Dinner menu\nChicken karahi Rs 900\nTea Rs 100\nPrice includes tax\nCard payment accepted" to DocumentPhotoCategory.Menus,
            "Restaurant receipt\nChicken pizza tea\nSubtotal 900\nTax 90\nTotal paid 990" to DocumentPhotoCategory.BillsReceipts,
            "National Identity Card\nCNIC 12345\nName Ali\nDate of birth 01 02 2000" to DocumentPhotoCategory.Identity,
            "City Laboratory\nPatient Ali\nLab report\nTest result hemoglobin 14" to DocumentPhotoCategory.Medical,
            "Boarding pass\nPassenger Ali\nFlight PK123\nSeat 4A Gate 5\nBooking reference AB123" to DocumentPhotoCategory.Tickets,
            "Dear Sir\nSubject Account request\nPlease update the address on my account\nRegards Ali" to DocumentPhotoCategory.FormsLetters,
            "Invoice 21\nTotal Rs 500" to DocumentPhotoCategory.BillsReceipts
        )
        for ((text, expected) in cases) assertEquals(text, expected, classifyDocumentPhoto(text, text.lines().size, 1)?.category)
    }

    @Test fun compressedCopiesAndLongReceiptsCanReachOcr() {
        assertTrue(isDocumentPhotoAnalysisCandidate(mediaItem(320, 1600).copy(fileSizeBytes = 12_000)))
        assertTrue(isDocumentPhotoAnalysisCandidate(mediaItem(480, 640).copy(fileSizeBytes = 8_000)))
        assertFalse(isDocumentPhotoAnalysisCandidate(mediaItem(200, 200)))
    }

    @Test fun recognizedTextKeepsItsReadableCaseAndLineBreaks() {
        val text = "Invoice 21\nTotal Rs 500\nPaid Thank You"
        assertEquals(text, classifyDocumentPhoto(text, 3, 1)?.recognizedText)
    }

    @Test fun cvsAndJobPostsAreSeparateEvenWhenTheAdvertMentionsSendingACv() {
        val cv = "Curriculum Vitae\nAli Khan\nProfessional summary Software engineer\nWork experience Developer\nEducation University\nSkills Kotlin SQL"
        val job = "We are hiring\nSoftware Developer\nSalary PKR 100000\nFull time\nApply now send your CV\nQualifications Graduate"
        assertEquals(DocumentPhotoCategory.Resumes, classifyDocumentPhoto(cv, 6, 2)?.category)
        assertEquals(DocumentPhotoCategory.Jobs, classifyDocumentPhoto(job, 6, 2)?.category)
        assertEquals(DocumentPhotoCategory.Resumes,
            classifyDocumentPhoto("Ali Khan\nDeveloper\nKotlin and SQL\nThree years experience", 4, 1, "Ali_CV.jpg")?.category)
        assertTrue(hasDocumentFilenameHint(mediaItem(800, 1200).copy(title = "Ali_CV.jpg")))
        assertTrue(documentCategoryAllowedInScreenshot(DocumentPhotoCategory.Jobs))
        assertTrue(documentCategoryAllowedInScreenshot(DocumentPhotoCategory.Resumes))
        assertFalse(documentCategoryAllowedInScreenshot(DocumentPhotoCategory.BillsReceipts))
    }

    private fun mediaItem(width: Int, height: Int) = MediaItem(
        id = "photo-$width-$height",
        albumId = "camera",
        type = MediaType.Photo,
        title = "Photo",
        dateLabel = "Today",
        width = width,
        height = height,
        mimeType = "image/jpeg",
        fileSizeBytes = 1_000_000L
    )
}
