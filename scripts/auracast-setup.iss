; Inno Setup script for AuraCast Windows Desktop Installer (no developer tools required by end users)
[Setup]
AppName=AuraCast
AppVersion=1.0.0
AppPublisher=AuraCast Project
DefaultDirName={autopf}\AuraCast
DefaultGroupName=AuraCast
OutputDir=..\dist\windows
OutputBaseFilename=AuraCast-Setup-1.0.0-win-x64
Compression=lzma2/ultra64
SolidCompression=yes
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
PrivilegesRequired=lowest

[Files]
Source: "..\windows\AuraCast.Desktop\bin\Release\net10.0-windows\win-x64\publish\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\AuraCast"; Filename: "{app}\AuraCast.exe"
Name: "{autodesktop}\AuraCast"; Filename: "{app}\AuraCast.exe"

[Run]
Filename: "{app}\AuraCast.exe"; Description: "Launch AuraCast"; Flags: nowait postinstall skipifsilent
