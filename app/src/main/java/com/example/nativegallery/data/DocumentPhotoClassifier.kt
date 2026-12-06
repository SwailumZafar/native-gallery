package com.example.nativegallery.data

import androidx.compose.runtime.Immutable

enum class DocumentPhotoCategory(val label: String) {
    BillsReceipts("Bills & receipts"),
    Menus("Menus"),
    FormsLetters("Forms & letters"),
    NotesTranscripts("Notes & transcripts"),
    Identity("IDs & certificates"),
    Medical("Medical"),
    Tickets("Tickets & travel"),
    Resumes("CVs & résumés"),
    Jobs("Job posts"),
    Other("Other")
}

@Immutable
data class DocumentPhotoClassification(
    val category: DocumentPhotoCategory,
    val recognizedText: String,
    val lineCount: Int
)

private val whitespaceRegex = Regex("""\s+""")
private val nonAlphaNumericRegex = Regex("""[^\p{L}\p{N}]+""")

internal fun documentCategoryAllowedInScreenshot(category: DocumentPhotoCategory): Boolean =
    category == DocumentPhotoCategory.Resumes || category == DocumentPhotoCategory.Jobs

private val categoryKeywords = mapOf(
    DocumentPhotoCategory.Resumes to setOf("curriculum vitae", "resume", "résumé", "cv", "professional summary", "work experience",
        "employment history", "education", "skills", "references", "career objective", "certifications", "portfolio"),
    DocumentPhotoCategory.Jobs to setOf("hiring", "vacancy", "vacancies", "apply now", "job opening", "job openings", "join our team",
        "salary", "full time", "part time", "walk in interview", "send your cv", "apply online", "job description", "qualifications", "recruitment"),
    DocumentPhotoCategory.Identity to setOf("passport", "cnic", "national identity", "identity card", "national id",
        "aadhaar", "aadhar", "driving licence", "driving license", "birth certificate", "certificate", "nationality", "surname"),
    DocumentPhotoCategory.Medical to setOf("prescription", "diagnosis", "patient", "hospital", "clinic", "doctor",
        "laboratory", "lab report", "test result", "dosage", "medicine", "rx", "radiology"),
    DocumentPhotoCategory.Tickets to setOf("boarding pass", "e ticket", "ticket", "flight", "departure", "arrival",
        "booking reference", "reservation", "seat", "gate", "passenger", "admit card", "pnr"),
    DocumentPhotoCategory.BillsReceipts to setOf(
        "receipt", "invoice", "subtotal", "total", "tax", "amount", "balance",
        "payment", "paid", "quantity", "qty", "price", "account", "bill", "due",
        "gst", "vat", "cgst", "sgst", "igst", "upi", "cash", "change", "merchant",
        "discount", "grand total", "tax invoice", "cash memo", "utility", "billing",
        "amount due", "net total", "order no", "ref no", "transaction", "rs", "inr",
        "usd", "pkr", "aed", "eur", "card", "visa", "mastercard", "cheque"
    ),
    DocumentPhotoCategory.Menus to setOf(
        "menu", "appetizer", "appetizers", "starter", "starters", "beverage",
        "beverages", "dessert", "desserts", "breakfast", "lunch", "dinner",
        "special", "specials", "served", "restaurant", "main course", "mains",
        "drinks", "mocktails", "cocktails", "coffee", "biryani", "pizza", "pasta",
        "burger", "sandwich", "salad", "soup", "platter", "thali", "combo",
        "takeaway", "dine in", "veg", "non veg", "allergens", "chef",
        "chicken", "beef", "mutton", "karahi", "tikka", "kebab", "shawarma", "naan", "paratha", "chai", "tea", "fries", "grill"
    ),
    DocumentPhotoCategory.FormsLetters to setOf(
        "application", "applicant", "form", "signature", "address", "date of birth",
        "dob", "telephone", "dear sir", "dear madam", "dear", "sincerely", "regards",
        "subject", "letter", "passport", "license", "licence", "certificate",
        "registration", "identity", "national id", "cnic", "aadhaar", "aadhar",
        "pan", "prescription", "diagnosis", "patient", "hospital", "clinic",
        "doctor", "rx", "agreement", "contract", "declaration", "notice", "issued",
        "expiry", "valid thru", "authorized", "authorised"
    ),
    DocumentPhotoCategory.NotesTranscripts to setOf(
        "transcript", "notes", "lecture", "meeting", "minutes", "course",
        "semester", "grade", "chapter", "assignment", "class", "syllabus",
        "homework", "exam", "quiz", "marks", "score", "cgpa", "gpa", "credits",
        "university", "college", "school", "institute", "student", "roll no",
        "department", "faculty", "definition", "summary", "formula", "theorem",
        "equation", "exercise", "agenda", "report card"
    )
)

fun classifyDocumentPhoto(
    text: String,
    lineCount: Int,
    blockCount: Int,
    fileName: String? = null
): DocumentPhotoClassification? {
    val normalized = text
        .lowercase()
        .replace(whitespaceRegex, " ")
        .trim()
    val meaningfulCharacterCount = normalized.count { it.isLetterOrDigit() }
    if (meaningfulCharacterCount < 12 || lineCount < 2) return null

    val keywordText = normalized
        .replace(nonAlphaNumericRegex, " ")
        .replace(whitespaceRegex, " ")
        .trim()
    val paddedKeywordText = " $keywordText "
    val wordCount = keywordText.split(' ').count { word -> word.length >= 2 }
    fun containsKeyword(keyword: String): Boolean =
        paddedKeywordText.contains(" $keyword ")

    val scores = categoryKeywords.mapValues { (_, keywords) ->
        keywords.count(::containsKeyword)
    }
    val explicitCategory = when {
        listOf("we are hiring", "job opening", "job openings", "vacancies", "walk in interview", "send your cv", "join our team").any(::containsKeyword) ||
            scores.getValue(DocumentPhotoCategory.Jobs) >= 3 -> DocumentPhotoCategory.Jobs
        listOf("curriculum vitae", "professional summary", "employment history", "career objective").any(::containsKeyword) ||
            (containsKeyword("work experience") && scores.getValue(DocumentPhotoCategory.Resumes) >= 2) ||
            (fileName?.lowercase()?.replace(nonAlphaNumericRegex, " ")?.split(' ')?.any { it in setOf("cv", "resume", "résumé") } == true) -> DocumentPhotoCategory.Resumes
        listOf("national identity", "identity card", "national id", "cnic", "passport", "aadhaar", "aadhar",
            "driving licence", "driving license", "birth certificate", "certificate").any(::containsKeyword) -> DocumentPhotoCategory.Identity
        listOf("prescription", "diagnosis", "lab report", "laboratory", "radiology").any(::containsKeyword) ||
            (scores.getValue(DocumentPhotoCategory.Medical) >= 2 && containsKeyword("patient")) -> DocumentPhotoCategory.Medical
        listOf("boarding pass", "e ticket", "booking reference", "admit card", "pnr").any(::containsKeyword) ||
            (containsKeyword("ticket") && scores.getValue(DocumentPhotoCategory.Tickets) >= 2) -> DocumentPhotoCategory.Tickets
        listOf("application form", "dear sir", "dear madam").any(::containsKeyword) ||
            (containsKeyword("dear") && listOf("sincerely", "regards", "subject").any(::containsKeyword)) -> DocumentPhotoCategory.FormsLetters
        listOf("receipt", "invoice", "tax invoice", "cash memo", "grand total", "amount due", "subtotal").any(::containsKeyword) ||
            (containsKeyword("paid") && containsKeyword("total")) ||
            (containsKeyword("transaction") && containsKeyword("amount")) -> DocumentPhotoCategory.BillsReceipts
        containsKeyword("menu") || scores.getValue(DocumentPhotoCategory.Menus) >= 3 -> DocumentPhotoCategory.Menus
        listOf("academic transcript", "report card", "meeting minutes", "lecture notes", "syllabus").any(::containsKeyword) -> DocumentPhotoCategory.NotesTranscripts
        else -> null
    }
    val strongest = scores.maxByOrNull { it.value }
    val strongestScore = strongest?.value ?: 0
    val keywordHitCount = scores.values.sum()
    val hasStrongDocumentPhrase = explicitCategory != null ||
        containsKeyword("receipt") ||
            containsKeyword("invoice") ||
            containsKeyword("tax invoice") ||
            containsKeyword("cash memo") ||
            containsKeyword("grand total") ||
            containsKeyword("amount due") ||
            containsKeyword("application form") ||
            containsKeyword("prescription") ||
            containsKeyword("academic transcript") ||
            containsKeyword("report card") ||
            containsKeyword("meeting minutes") ||
            containsKeyword("lecture notes") ||
            containsKeyword("dear sir") ||
            containsKeyword("dear madam")
    val socialUiSignalCount = setOf(
        "follow", "followers", "reply", "write a comment", "reels", "likes", "send a chat"
    ).count(::containsKeyword)
    if (socialUiSignalCount >= 1 && keywordHitCount < 3 && !hasStrongDocumentPhrase) return null
    val hasDocumentStructure =
        (
            meaningfulCharacterCount >= 110 &&
                wordCount >= 16 &&
                lineCount >= 5 &&
                blockCount >= 2
            ) ||
            (meaningfulCharacterCount >= 160 && wordCount >= 24 && lineCount >= 4)
    val hasDocumentVocabulary =
        (strongestScore >= 2 && meaningfulCharacterCount >= 26 && lineCount >= 2) ||
            (keywordHitCount >= 3 && meaningfulCharacterCount >= 28 && lineCount >= 2) ||
            (hasStrongDocumentPhrase && meaningfulCharacterCount >= 14 && lineCount >= 2)

    if (!hasDocumentStructure && !hasDocumentVocabulary) return null

    val category = when {
        explicitCategory != null -> explicitCategory
        strongestScore >= 2 -> strongest!!.key
        else -> DocumentPhotoCategory.Other
    }
    return DocumentPhotoClassification(
        category = category,
        recognizedText = text.trim().take(12_000),
        lineCount = lineCount
    )
}
