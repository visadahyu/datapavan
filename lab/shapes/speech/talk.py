# SPDX-License-Identifier: Apache-2.0
"""Made-up conversations, one from each seed, so that no two sessions say the same (a review of 2026-12-22: a session that
replays one script is that script again, however often it is recorded, and says nothing new of how talk breaks up).

Sentences are filled from lists written for this lab. There are two sets, with no sentence of one in the other: "training" and
"heldout". A turn is one sentence, a few, or a long stretch; who speaks next, the pause between and the odd word in the other's turn
are drawn. The shares, lengths and pauses below are the lab's choice, not measured of people: long stretches, some just under a
window of the rule and some over it, are more common than in most talk, since only they try it.
"""
import random

TURNS = ((0.62, 1, 1), (0.22, 2, 4), (0.16, 5, 14))  # share of the turns, least and most sentences
PAUSE_MS = (150, 1400)
BACK = 0.35  # how often a long turn has the other's short word in it
STRETCH = (0.85, 1.25)  # each speaker's own pace, longer is slower

SETS = {
    "training": {
        "words": {
            "thing": ["the shed door", "the old lamp", "the water tank", "the garden wall", "the small boat", "the kitchen table", "the back fence", "the bicycle",
                      "the wood stove", "the roof ladder", "the front gate", "the greenhouse"],
            "person": ["my sister", "the carpenter", "our neighbour", "the man from the shop", "your cousin", "the woman next door", "my uncle", "the painter"],
            "place": ["behind the barn", "in the cellar", "under the stairs", "by the river", "at the market", "near the station", "in the yard", "up in the loft"],
            "time": ["on Sunday", "last week", "this morning", "after the rain", "before lunch", "two days ago", "in the spring", "late in the evening"],
            "how": ["slowly", "with great care", "in one afternoon", "without any help", "twice", "in the dark", "far too quickly", "as well as I could"],
            "part": ["the hinge", "the handle", "the cable", "the lower board", "the lock", "the rubber ring", "the left side", "the paint"],
            "number": ["three", "four", "seven", "eleven", "fifteen", "about twenty", "nearly forty", "ninety"],
        },
        "long": [
            "{person} looked at {thing} {time} and said that {part} would have to be changed.", "I found {thing} {place}, and it was in better shape than I had thought.",
            "We measured it {number} times, and each time {part} came out a little shorter.", "If {part} breaks again, we should ask {person} to do it {how}.",
            "I carried {thing} up from where it stood {place}, and then {person} helped me to clean {part}.", "It took me {number} minutes to get {part} loose.",
            "What worries me is not {thing}, it is what lies {place}.", "{person} told me a story about {thing} that I still do not believe.",
            "I worked on it {how}, and by the end {part} moved again.", "There were {number} nails in it, and every one of them was bent.",
            "After that we sat {place} and talked about {thing} until it got cold.", "The last time I saw {person}, {thing} was still in one piece.",
            "You have to hold {part} with one hand and turn it {how} with the other.", "They wanted {number} coins for {thing}, which is more than I paid for the whole house.",
        ],
        "short": ["Did you see {thing}?", "I will ask {person}.", "It is {place}.", "We could do it {time}.", "No, that was {thing}.", "Is {part} still there?", "I think it was {number}.",
                  "Yes, {time}.", "Then leave it {place}.", "That sounds right to me.", "I am not so sure about that.", "Who told you so?", "Good, then we agree."],
        "back": ["Right.", "I see.", "Oh yes.", "Really?", "Of course."],
    },
    "heldout": {
        "words": {
            "dish": ["the lentil soup", "the plum cake", "the rye bread", "the baked fish", "the bean stew", "the apple pie", "the cold salad", "the mushroom rice"],
            "guest": ["the twins", "her teacher", "the whole choir", "a friend of mine", "the new doctor", "their grandfather", "the bus driver", "his old boss"],
            "tool": ["a wooden spoon", "the big pot", "a sharp knife", "the iron pan", "a clean towel", "the hand mill", "a glass jar", "the oven tray"],
            "spice": ["salt", "black pepper", "a little ginger", "dried mint", "some mustard", "cinnamon", "lemon peel", "too much garlic"],
            "when": ["at noon", "by six o'clock", "every winter", "on her birthday", "during the holidays", "the night before", "once a month", "as soon as you can"],
            "amount": ["half a cup", "two spoons", "a whole kilo", "just a pinch", "a dozen", "three slices", "a quarter", "more than enough"],
        },
        "long": [
            "First you warm {tool}, then you add {amount} of flour, and only at the end comes {spice}.", "{guest} asked for {dish} again, although nobody had finished it {when}.",
            "My mother always made {dish} with {spice}, and she never wrote the recipe down.", "You will need {tool} and {amount} of butter, and a good deal of patience.",
            "When {guest} came to visit, we had nothing but {dish} and {amount} of cheese.", "Let it stand under {tool} until the top is dry and the sides come away.",
            "I once put {spice} into {dish} by mistake, and now everybody wants it that way.", "The secret is to stir with {tool} and never to hurry, not even {when}.",
            "They served {dish} to {guest}, who had {amount} and then fell asleep in the chair.", "If it tastes of nothing, try {spice}, and if that does not help, start again.",
            "The market has fresh herbs {when}, but {spice} you can buy all year round.", "She cut it with {tool} into pieces so thin that you could read through them.",
        ],
        "short": ["Shall I bring {dish}?", "Put in {amount}.", "We eat {when}.", "Where is {tool}?", "Not without {spice}.", "Ask {guest} first.", "It smells wonderful.", "Is there any left?",
                  "Mine never rises.", "How long does it take?", "Then I will set the table.", "Taste it again."],
        "back": ["Mm.", "Lovely.", "Go on.", "And then?", "Exactly so."],
    },
}


def turns(pool, seed):
    """A conversation without end: each turn's (side, pause in ms after the end of the last one, below 0 within it, text). The first
    thing it gives is each side's pace. A trial has the training texts, in an order of its own."""
    of, r = SETS["training" if pool == "trial" else pool], random.Random(f"{pool} talk {seed}")

    def sentence(kind):
        words = {k: r.choice(v) for k, v in of["words"].items()}
        text = r.choice(of[kind]).format(**words)
        return text[0].upper() + text[1:]

    yield {side: round(r.uniform(*STRETCH), 2) for side in "AB"}
    side = r.choice("AB")
    while True:
        kind = r.random()
        for share, least, most in TURNS:
            if kind < share:
                break
            kind -= share
        n = r.randint(least, most)
        yield side, r.randint(*PAUSE_MS), " ".join(sentence("short" if n == 1 and r.random() < 0.7 else "long") for _ in range(n))
        other = "B" if side == "A" else "A"
        if n > 4 and r.random() < BACK:
            yield other, -r.randint(1500, 4000), r.choice(of["back"])
        # The other answers, but for one turn in eight.
        side = side if r.random() < 0.125 else other
