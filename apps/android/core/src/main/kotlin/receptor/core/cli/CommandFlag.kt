package receptor.core.cli

enum class CommandFlag(val option: String) {
    ALL("all"), KEEP_GOING("keep-going");

    val parser = ArgumentParser { args, _ -> args.flag(option) }
}
