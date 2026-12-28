import Foundation

extension IosCommand {
    private static let healthTimes = [
        CommandOption(name: "time", value: "WHEN", help: "when it happened (2026-11-09T07:30 or 2h ago as 2h); default now. For exercise and nutrition, the start"),
        CommandOption(name: "end", value: "WHEN", help: "exercise and nutrition: when it ended"),
        CommandOption(name: "minutes", value: "N", help: "exercise and nutrition: length if --end isn't given (default 60 for exercise, 1 for nutrition)"),
    ]

    private static let healthOut = CommandOption(
        name: "out",
        value: "PATH",
        help: "write the results to a file in out/health/ instead; Receptor names it and deletes it after a day"
    )
    private static let healthDays = CommandOption(
        name: "days",
        value: "7|30|90",
        help: "complete days, ending yesterday (default 7)"
    )

    var healthOptions: [CommandOption] {
        switch self {
        case .healthRead:
            [
                CommandOption(name: "limit", value: "N", help: "show at most N records (default 1000)"),
                CommandOption(name: "since", value: "WHEN", help: "records since this time (default 24h)"),
                Self.healthOut,
            ]
        case .healthDaily:
            [
                CommandOption(name: "since", value: "DATE", help: "first day (default 6 days before today)"),
                CommandOption(name: "until", value: "DATE", help: "last day, included (default today)"),
                Self.healthOut,
            ]
        case .healthSummary:
            [Self.healthDays, Self.healthOut]
        case .healthChart:
            [Self.healthDays]
        case .healthWrite:
            [
                CommandOption(name: "id", value: "ID", help: "your own ID for the entry; writing the same ID again updates it (required)"),
                CommandOption(name: "from", value: "-", help: "up to 20 entries from stdin: JSON Lines with the same names as these options"),
            ] + Self.healthTimes + [
                CommandOption(name: "kg", value: "KG", help: "weight: kilograms"),
                CommandOption(name: "percent", value: "PCT", help: "body_fat: percentage"),
                CommandOption(name: "kind", value: HealthExerciseKind.choices, help: "exercise: kind (default strength)"),
                CommandOption(name: "title", value: "TEXT", help: "exercise: title; nutrition: name of the food or meal"),
                CommandOption(name: "notes", value: "TEXT", help: "exercise: notes"),
                CommandOption(name: "kcal", value: "KCAL", help: "nutrition: energy"),
                CommandOption(name: "protein", value: "G", help: "nutrition: protein grams"),
                CommandOption(name: "carbs", value: "G", help: "nutrition: carbohydrate grams"),
                CommandOption(name: "fat", value: "G", help: "nutrition: fat grams"),
            ]
        case .healthDelete:
            [
                CommandOption(name: "id", value: "ID", help: "an ID you gave health write (repeat for more)"),
                CommandOption(name: "since", value: "WHEN", help: "your entries from this time"),
                CommandOption(name: "until", value: "WHEN", help: "your entries until this time; a date includes that day (default now)"),
            ]
        default:
            []
        }
    }
}
