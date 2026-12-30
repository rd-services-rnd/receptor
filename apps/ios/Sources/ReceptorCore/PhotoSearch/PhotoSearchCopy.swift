public enum PhotoSearchCopy {
    public static let sectionTitle = "Photo search"
    public static let subjectSwitchTitle = "Search photos by subject"
    public static let textSwitchTitle = "Search text in photos"
    public static func switchesFooter(isPad: Bool) -> String {
        "Your \(isPad ? "iPad" : "iPhone") does this itself, without sending your photos to Apple or Receptor. Agents get results only for photos they can already see."
    }
    public static let subjectBiometricReason = "Turn on photo subject search"
    public static let textBiometricReason = "Turn on photo text search"
    public static let deleteFailedMessage = "Receptor couldn't delete saved search data yet. It will try again."
    public static let saveFailedMessage = "That didn't work. Nothing changed. Try again."
    public static let clearActionTitle = "Clear photo index"
    public static let clearConfirmTitle = "Clear photo index?"
    public static let clearConfirmAction = "Clear"
    public static let emptyIndexSummary = "Nothing saved yet"
    public static let activityClearedLine = "Cleared the photo search index"
    public static let activitySubjectsDone = "Checked photo subjects"
    public static let activitySubjectsAttempt = "check photo subjects"
    public static let sheetSummary = "Save a numbered contact sheet JPEG of 2 to 48 photos"
    public static let sheetDetails = "Each thumbnail fits inside a square cell without cropping and keeps no location or other metadata."
    public static let skillDraft = "`receptor photos search` filters by date or album. `photo_search` in `receptor status` shows whether "
        + "`--subject` and `--text` are on. `receptor photos subjects` lists the subject labels. "
        + "If a subject finds nothing, try a broader one."
    public static let lookThroughSheets = "To see what's in recent ones, look through numbered sheets with --sheet."
    public static let recentSkillDraft = "To find something in recent photos, look through numbered sheets, newest first: "
        + "`receptor photos search --limit \(ContactSheetLayout.maxSheetPhotos) --sheet recent-1.jpg --fields number,id,time`, then open the sheet "
        + "with the view tool. For the next sheet, add --until with the time of the last photo. Stop once you've found some, "
        + "or after three sheets, and say how many photos you looked at. If you find nothing, say so and ask what to look for instead. "
        + "Older photos can be searched by subject when the owner turns on “\(subjectSwitchTitle)” under Photos in Receptor. "
        + "If it's on and every photo has been searched, use `--subject` instead."
    public static let sheetSkillDraft = "`receptor photos search --sheet <path>` and `receptor photos sheet <ids>` "
        + "save up to \(ContactSheetLayout.maxSheetPhotos) numbered thumbnails in one JPEG."

    public static func usedSummary(_ formattedSize: String) -> String {
        "\(formattedSize) used"
    }

    public static func clearConfirmBody(formattedSize: String, isAnyOn: Bool) -> String {
        "Deletes \(formattedSize) of saved search data." + (isAnyOn ? " Receptor builds it again while photo search is on." : "")
    }
}
