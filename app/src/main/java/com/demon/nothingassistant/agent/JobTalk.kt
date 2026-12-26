package com.demon.nothingassistant.agent

/** What people say about a job that is in hand: carry on, drop it, or add something to it. */
object JobTalk {
    private val I = RegexOption.IGNORE_CASE
    private val go = Regex("^(?:(?:ok(?:ay)?|yes|yeah|now|please|hey)[ ,]+)*(?:continue|carry on|keep going|go on|resume)(?: (?:(?:the |that |my )?(?:task|job)|from there))?(?: (?:now|please))?$", I)
    private val myPart = Regex("^(?:(?:ok(?:ay)?|yes|yeah)[ ,]+)*(?:done|i(?:'m| am) (?:done|finished)|i(?:'ve| have)? (?:entered it|logged in|signed in|done (?:it|that)))(?:[ ,]+(?:now|continue|carry on))?$", I)
    private val stop = Regex("^(?:(?:ok(?:ay)?|no|hey|please)[ ,]+)*(?:cancel|stop|forget|drop|leave|never ?mind|abort)(?: (?:it|that|this|the task|the job|about it))?$", I)
    private val add = Regex("^(?:and |also |then |after that |plus |also make sure |make sure |once (?:that(?:'s| is) )?done )", I)

    fun continues(t: String): Boolean = go.matches(t.trim())
    /** "Done" / "I've logged in": only means carry on when the job had handed something over. */
    fun finishedMyPart(t: String): Boolean = myPart.matches(t.trim())
    fun stops(t: String): Boolean = stop.matches(t.trim())
    fun adds(t: String): Boolean = add.containsMatchIn(t.trim())
}
