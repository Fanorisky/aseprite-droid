// Aseprite
// Copyright (C) 2018  David Capello
//
// This program is distributed under the terms of
// the End-User License Agreement for Aseprite.

#ifdef HAVE_CONFIG_H
  #include "config.h"
#endif

#ifndef ENABLE_SCRIPTING
  #error ENABLE_SCRIPTING must be defined
#endif

#include "app/app.h"
#include "app/commands/command.h"
#if LAF_ANDROID
  #include "app/commands/commands.h"
  #include "app/context.h"
  #include "app/file_selector.h"
  #include "ui/alert.h"
#endif
#include "app/ini_file.h"
#include "app/launcher.h"
#include "base/fs.h"
#include "base/fstream_path.h"

#include <fstream>

namespace app {

using namespace ui;

class OpenScriptFolderCommand : public Command {
public:
  OpenScriptFolderCommand();

protected:
  void onExecute(Context* context);
};

OpenScriptFolderCommand::OpenScriptFolderCommand() : Command(CommandId::OpenScriptFolder())
{
}

void OpenScriptFolderCommand::onExecute(Context* context)
{
  std::string path = app::main_config_filename();
  path = base::get_file_path(path);
  path = base::join_path(path, "scripts");
  if (!base::is_directory(path)) {
    // Create "scripts" folder for first time
    base::make_directory(path);
    // Create README.txt file
    std::ofstream os(FSTREAM_PATH(base::join_path(path, "README.txt")));
    os << "Put your scripts here and restart Aseprite to see them in File > Scripts\n"
       << "\n"
       << "Scripts are .lua files, you can find more information here:\n"
       << "\n"
       << "  https://github.com/aseprite/api\n"
       << "\n";
  }
#if LAF_ANDROID
  base::paths selected;
  if (!app::show_file_selector("Import Lua Scripts",
                               "",
                               { "lua" },
                               FileSelectorType::OpenMultiple,
                               selected))
    return;

  for (const auto& filename : selected) {
    if (!base::has_file_extension(filename, { "lua" }))
      continue;
    const auto destination = base::join_path(path, base::get_file_name(filename));
    if (base::is_file(destination) &&
        ui::Alert::show("Replace Script<<A script with this name already exists.||&Replace||&Cancel") !=
          1)
      continue;
    base::copy_file(filename, destination, true);
  }

  context->executeCommand(Commands::instance()->byId(CommandId::Refresh()));
#else
  app::launcher::open_folder(path);
#endif
}

Command* CommandFactory::createOpenScriptFolderCommand()
{
  return new OpenScriptFolderCommand;
}

} // namespace app
