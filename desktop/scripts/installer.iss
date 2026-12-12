; Inno Setup script for iDuanJu Windows x64 installer (supports silent auto-update & version rollback)
#ifndef AppVersion
  #define AppVersion "1.0.0"
#endif
#ifndef SourceDir
  #define SourceDir "..\build\windows\x64\runner\Release"
#endif
#ifndef OutputDir
  #define OutputDir "..\dist"
#endif
#ifndef OutputBaseName
  #define OutputBaseName "iDuanJu-windows-x64-setup"
#endif

[Setup]
AppId={{8E92D67B-4B6A-4F8C-9E3A-1D2E5F8A7C01}
AppName=戒不掉
AppVersion={#AppVersion}
AppVerName=戒不掉 {#AppVersion}
AppPublisher=iDuanJu
DefaultDirName={localappdata}\iDuanJu
DefaultGroupName=戒不掉
AllowNoIcons=yes
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
OutputDir={#OutputDir}
OutputBaseFilename={#OutputBaseName}
Compression=lzma2/ultra64
SolidCompression=yes
WizardStyle=modern
DisableProgramGroupPage=yes
UsePreviousAppDir=yes
CloseApplications=force
CloseApplicationsFilter=jiebudiao_desktop.exe
RestartApplications=yes
UninstallDisplayIcon={app}\jiebudiao_desktop.exe
VersionInfoVersion=1.0.0.0
; Allow seamless downgrade / rollback over a newer version
DisableWelcomePage=no

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "创建桌面快捷方式 (Create a desktop shortcut)"; GroupDescription: "附加任务:"; Flags: unchecked

[Files]
Source: "{#SourceDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\戒不掉"; Filename: "{app}\jiebudiao_desktop.exe"
Name: "{autodesktop}\戒不掉"; Filename: "{app}\jiebudiao_desktop.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\jiebudiao_desktop.exe"; Description: "立即启动 戒不掉"; Flags: nowait postinstall skipifsilent
Filename: "{app}\jiebudiao_desktop.exe"; Flags: nowait skipifnotsilent

[UninstallDelete]
Type: files; Name: "{app}\.iduanju-installed"
