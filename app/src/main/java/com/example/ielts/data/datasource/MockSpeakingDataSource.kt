package com.example.ielts.data.datasource

/** Một bước trong phần Speaking: hết [seconds] giây sẽ tự chuyển bước tiếp theo. */
data class SpeakingStep(val part: String, val prompt: String, val seconds: Int)

/** Câu hỏi Speaking tự soạn cho bài thi thử, theo cấu trúc Part 1 - 2 - 3 (tổng 11 phút). */
object MockSpeakingDataSource {

    fun getSteps(testNumber: Int): List<SpeakingStep> = if (testNumber == 2) {
        build(
            part1 = listOf(
                "Do you live in a house or an apartment?",
                "What do you like most about your neighbourhood?",
                "How often do you use public transport?",
                "What kind of weather do you enjoy?",
                "Do you prefer reading on paper or on a screen?",
                "What did you like to read as a child?"
            ),
            cueCard = "Describe a skill you would like to learn.\n\nYou should say:\n• what the skill is\n• why you want to learn it\n• how you would learn it\nand explain how this skill would help you in the future.",
            part3 = listOf(
                "Which skills do young people need most today? Why?",
                "Should schools teach practical skills such as cooking or managing money?",
                "Is it harder for older people to learn new skills?",
                "How might technology change the way people learn in the future?"
            )
        )
    } else {
        build(
            part1 = listOf(
                "Do you work or are you a student?",
                "What do you enjoy most about your studies or job?",
                "How do you usually spend your weekends?",
                "Do you prefer spending time alone or with friends?",
                "What kind of music do you listen to?",
                "Has your taste in music changed over the years?"
            ),
            cueCard = "Describe a place you visited that you would like to return to.\n\nYou should say:\n• where it is\n• when you went there\n• what you did there\nand explain why you would like to go back.",
            part3 = listOf(
                "Why do people enjoy travelling to new places?",
                "What problems can tourism cause for local communities?",
                "Should governments limit the number of visitors to famous sites?",
                "How will the way people travel change in the next twenty years?"
            )
        )
    }

    private fun build(part1: List<String>, cueCard: String, part3: List<String>): List<SpeakingStep> =
        part1.map { SpeakingStep("Part 1 • Hỏi đáp ngắn", it, 40) } +
            SpeakingStep("Part 2 • Chuẩn bị 1 phút", cueCard, 60) +
            SpeakingStep("Part 2 • Nói tối đa 2 phút", cueCard, 120) +
            part3.map { SpeakingStep("Part 3 • Thảo luận", it, 60) }
}
