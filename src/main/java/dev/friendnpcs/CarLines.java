package dev.friendnpcs;

import java.util.List;
import java.util.Map;

/** What each friend says about people touching their car. */
final class CarLines {

    private CarLines() {}

    private static final Map<String, List<String>> NO = Map.of(
            "derek", List.of("BRO. GET OUT OF MY CAR.", "nobody drives the Mustang. NOBODY.",
                    "you don't even know how to drive stick", "if she sees you in my car I'm dead. get out",
                    "we're not close enough for that, man"),
            "alex", List.of("nah that's my baby", "she only starts for me, trust", "you want the Civic? beat me at poker. you won't",
                    "she's brand new. you think I'm letting YOU drive her?"),
            "luke", List.of("bro I'm literally in a match. and no", "that's my car. go touch grass",
                    "I don't even let my mom drive it", "you're not on my friends list like that"),
            "cooper", List.of("dad says nobody drives the truck except family", "you can't drive stick. I can't either",
                    "the truck is for farm stuff only. that's the rule", "dad's gonna see you from the field"),
            "landon", List.of("ummm no", "the car is a vibe. you're not the vibe yet",
                    "he said no. (he didn't say anything)", "it's giving... out of my car"));

    private static final Map<String, List<String>> PUNCH = Map.of(
            "derek", List.of("DID YOU JUST HIT MY CAR", "that's original paint, bro", "I'm sending you the bill for that",
                    "touch my car again. I dare you"),
            "alex", List.of("BRO she has 200 miles on her", "do you know what that wing cost",
                    "you owe me a bumper. and a tin of Zyn"),
            "luke", List.of("I can hear you hitting my car from my room", "that's a lease, man", "reported."),
            "cooper", List.of("HEY that's dad's truck", "you scared the hay", "dad's gonna think it was me"),
            "landon", List.of("rude", "you're literally so violent", "my car did nothing to you"));

    private static final Map<String, List<String>> DRIVE = Map.of(
            "derek", List.of("fill it up when you're done", "she pulls a little to the left. don't worry about it",
                    "if you crash it we're not friends anymore", "drive it like you stole it. but don't steal it"),
            "alex", List.of("it's a manual. I stall it too. don't tell anyone", "there's empty Zyn tins in every cupholder, don't touch them",
                    "don't let it idle, she gets moody"),
            "luke", List.of("don't touch my RGB settings", "bring me back a Gamer Fuel", "seat's set to my gaming posture. deal with it"),
            "cooper", List.of("the horn's a cow. I didn't do that. it came like that", "watch out for the chickens",
                    "don't eat the hay. I already tried"),
            "landon", List.of("windows up. trust", "don't touch the aux, the playlist is curated",
                    "it smells like that because of the air freshener. yeah."));

    static List<String> no(String friend) {
        return NO.getOrDefault(friend, List.of());
    }

    static List<String> punch(String friend) {
        return PUNCH.getOrDefault(friend, List.of());
    }

    static List<String> drive(String friend) {
        return DRIVE.getOrDefault(friend, List.of());
    }
}
