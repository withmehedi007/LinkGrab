package app.linkgrab

/** Decides whether a video that was downloaded before is worth downloading again. */
object Copies {
    /**
     * Sites describe the same file slightly differently, for example 576 for a video that is really 540
     * wide. A real step up, such as 720 to 1080, is much bigger than this margin.
     */
    private const val REAL_STEP = 1.15

    /** [had] is what the site offered last time, or the measured size when that is unknown. 0 means unknown. */
    fun offersBetter(had: Int, now: Int): Boolean = had > 0 && now > had * REAL_STEP

    /** Whether a finished download may replace the older file. Both sizes are measured from the files. */
    fun replaces(old: Int, new: Int): Boolean = new > old
}
