package com.example.nativegallery.data

import androidx.compose.runtime.Immutable

enum class DocumentPhotoCategory(val label: String) {
    BillsReceipts("Bills & receipts"),
    Menus("Menus"),
    FormsLetters("Forms & letters"),
    NotesTranscripts("Notes & transcripts"),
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

private val categoryKeywords = mapOf(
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
        "takeaway", "dine in", "veg", "non veg", "allergens", "chef"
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
    blockCount: Int
): DocumentPhotoClassification? {
    val normalized = text
        .lowercase()
        .replace(whitespaceRegex, " ")
        .trim()
    val meaningfulCharacterCount = normalized.count { it.isLetterOrDigit() }
    if (meaningfulCharacterCount < 24 || lineCount < 2) return null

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
    val strongest = scores.maxByOrNull { it.value }
    val strongestScore = strongest?.value ?: 0
    val keywordHitCount = scores.values.sum()
    val hasStrongDocumentPhrase =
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
            (hasStrongDocumentPhrase && meaningfulCharacterCount >= 26 && lineCount >= 2)

    if (!hasDocumentStructure && !hasDocumentVocabulary) return null

    val strongPhraseCategory = when {
        containsKeyword("receipt") ||
            containsKeyword("invoice") ||
            containsKeyword("tax invoice") ||
            containsKeyword("cash memo") ||
            containsKeyword("grand total") ||
            containsKeyword("amount due") ||
            containsKeyword("subtotal") -> DocumentPhotoCategory.BillsReceipts
        containsKeyword("application form") ||
            containsKeyword("prescription") ||
            containsKeyword("dear sir") ||
            containsKeyword("dear madam") -> DocumentPhotoCategory.FormsLetters
        containsKeyword("academic transcript") ||
            containsKeyword("report card") ||
            containsKeyword("meeting minutes") ||
            containsKeyword("lecture notes") -> DocumentPhotoCategory.NotesTranscripts
        else -> null
    }
    val category = when {
        strongestScore >= 2 -> strongest!!.key
        strongPhraseCategory != null -> strongPhraseCategory
        else -> DocumentPhotoCategory.Other
    }
    return DocumentPhotoClassification(
        category = category,
        recognizedText = normalized.take(4_000),
        lineCount = lineCount
    )
}
