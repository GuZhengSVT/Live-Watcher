Unicode true
!include "MUI2.nsh"
!include "x64.nsh"
!define PRODUCT "Live Watcher"
!define KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\LiveWatcher"
Name "${PRODUCT}"
OutFile "..\dist\Live-Watcher-${VERSION}-Windows-x64-Setup.exe"
InstallDir "$LOCALAPPDATA\Programs\LiveWatcher"
InstallDirRegKey HKCU "${KEY}" "InstallLocation"
RequestExecutionLevel user
SetCompressor /SOLID lzma
SetCompressorDictSize 32
VIProductVersion "${VERSION}"
VIAddVersionKey "ProductName" "${PRODUCT}"
VIAddVersionKey "FileDescription" "Live Watcher 安装程序"
VIAddVersionKey "FileVersion" "${VERSION}"
VIAddVersionKey "LegalCopyright" "Copyright © 2026 GuZhengSVT"
!define MUI_ICON "..\LiveWatcher.ico"
!define MUI_UNICON "..\LiveWatcher.ico"
!define MUI_ABORTWARNING
!insertmacro MUI_PAGE_WELCOME
!define MUI_DIRECTORYPAGE_TEXT_TOP "请选择当前账户可写的安装目录。点击“浏览”选择文件夹，或直接输入完整路径。关注、周表和设置将保留在用户数据目录。"
!define MUI_PAGE_CUSTOMFUNCTION_LEAVE CheckDestination
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!define MUI_FINISHPAGE_RUN "$INSTDIR\LiveWatcher.exe"
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "SimpChinese"

!macro CheckRunning
  SetRegView 64
  System::Call 'kernel32::OpenEventW(i 2, i 0, w "Local\LiveWatcher.Desktop") p.r0'
  ${If} $0 != 0
    System::Call 'kernel32::CloseHandle(p r0)'
    MessageBox MB_OK|MB_ICONEXCLAMATION "请右键单击托盘中的 Live Watcher 图标，选择“退出”后重试。" /SD IDOK
    SetErrorLevel 2
    Abort
  ${EndIf}
!macroend

Function .onInit
  ${IfNot} ${RunningX64}
    MessageBox MB_OK|MB_ICONSTOP "需要 64 位 Windows。" /SD IDOK
    Abort
  ${EndIf}
  SetRegView 64
  ReadRegStr $1 HKLM "SOFTWARE\Microsoft\Windows NT\CurrentVersion" "CurrentBuildNumber"
  ${If} $1 < 19041
    MessageBox MB_OK|MB_ICONSTOP "需要 Windows 10 版本 2004 或更高版本。" /SD IDOK
    Abort
  ${EndIf}
FunctionEnd

Function CheckDestination
  ${If} ${FileExists} "$INSTDIR\*.*"
  ${AndIfNot} ${FileExists} "$INSTDIR\LiveWatcher.exe"
    FindFirst $0 $1 "$INSTDIR\*.*"
    ${DoWhile} $1 != ""
      ${If} $1 != "."
      ${AndIf} $1 != ".."
        FindClose $0
        MessageBox MB_OK|MB_ICONEXCLAMATION "为避免覆盖其他文件，请选择空文件夹或已有的 Live Watcher 安装目录。" /SD IDOK
        Abort
      ${EndIf}
      FindNext $0 $1
    ${Loop}
    FindClose $0
  ${EndIf}
  !insertmacro CheckRunning
FunctionEnd

Function un.onInit
  !insertmacro CheckRunning
FunctionEnd

Section
  Call CheckDestination
  ReadRegStr $2 HKCU "Software\Microsoft\Windows\CurrentVersion\Run" "LiveWatcher"
  SetOutPath "$INSTDIR"
  File /r /x "*.pdb" "..\dist\release\*"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  CreateShortCut "$SMPROGRAMS\Live Watcher.lnk" "$INSTDIR\LiveWatcher.exe"
  CreateShortCut "$DESKTOP\Live Watcher.lnk" "$INSTDIR\LiveWatcher.exe"
  WriteRegStr HKCU "${KEY}" "DisplayName" "${PRODUCT}"
  WriteRegStr HKCU "${KEY}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKCU "${KEY}" "Publisher" "GuZhengSVT"
  WriteRegStr HKCU "${KEY}" "DisplayIcon" "$INSTDIR\LiveWatcher.exe"
  WriteRegStr HKCU "${KEY}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${KEY}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
  WriteRegStr HKCU "${KEY}" "QuietUninstallString" '"$INSTDIR\Uninstall.exe" /S'
  WriteRegDWORD HKCU "${KEY}" "NoModify" 1
  WriteRegDWORD HKCU "${KEY}" "NoRepair" 1
  ${If} $2 != ""
    WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Run" "LiveWatcher" '"$INSTDIR\LiveWatcher.exe" --tray'
  ${EndIf}
SectionEnd

Section "Uninstall"
  Delete "$DESKTOP\Live Watcher.lnk"
  Delete "$SMPROGRAMS\Live Watcher.lnk"
  DeleteRegValue HKCU "Software\Microsoft\Windows\CurrentVersion\Run" "LiveWatcher"
  DeleteRegKey HKCU "${KEY}"
  !include "..\dist\uninstall-files.nsh"
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
SectionEnd
