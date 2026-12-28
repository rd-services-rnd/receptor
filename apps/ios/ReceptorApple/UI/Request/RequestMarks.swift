enum RequestMarks {
    static func listTexts(_ request: CommandAsk, deviceNoun: String) -> [String] {
        listTexts(leavesDevice: request.leavesDevice, undone: request.undoneBand, deviceNoun: deviceNoun)
    }

    static func listTexts(_ step: AskedAct, deviceNoun: String) -> [String] {
        listTexts(leavesDevice: step.command.leavesDevice, undone: step.change?.band, deviceNoun: deviceNoun)
    }

    private static func listTexts(leavesDevice: Bool, undone: String?, deviceNoun: String) -> [String] {
        [leavesDevice ? "Leaves this \(deviceNoun)" : nil, undone].compactMap { $0 }
    }
}
