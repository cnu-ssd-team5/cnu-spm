param()
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$outputDir = Join-Path $projectRoot ('build/whitebox-qa/' + $stamp)
[void][IO.Directory]::CreateDirectory($outputDir)
$compiler = if ($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin/javac.exe'))) { Join-Path $env:JAVA_HOME 'bin/javac.exe' } else { (Get-Command javac.exe -ErrorAction Stop).Source }
$runtime = Join-Path (Split-Path -Parent $compiler) 'java.exe'
$sources = @(
    foreach ($sourceRoot in @((Join-Path $projectRoot 'src'), $PSScriptRoot)) {
        foreach ($sourceFile in Get-ChildItem -LiteralPath $sourceRoot -Recurse -Filter '*.java' -File) {
            $sourcePackage = [regex]::Match([IO.File]::ReadAllText($sourceFile.FullName), '(?m)^\s*package\s+([\w.]+)\s*;')
            $packagePath = $sourcePackage.Groups[1].Value.Replace('.', [IO.Path]::DirectorySeparatorChar)
            $expectedSource = [IO.Path]::Combine($sourceRoot, $packagePath, $sourceFile.Name)
            if ($sourceFile.FullName -ne $expectedSource) {
                throw ('Source package path mismatch: ' + $sourceFile.FullName + ' -> ' + $expectedSource)
            }
            $sourceFile.FullName
        }
    }
)
Write-Host ('Source package layout verified: ' + $sources.Count + ' files')
& $compiler --release 17 -encoding UTF-8 -d $outputDir @sources
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Get-ChildItem -LiteralPath (Join-Path $projectRoot 'resources') | Copy-Item -Destination $outputDir -Recurse -Force
$map = Join-Path $projectRoot 'resources/map/chonnam-campus.osm'
$failures = 0
foreach ($suite in @('campus.timetable.CalendarDragTest','campus.ui.CalendarIntegrationTest','campus.ui.MapViewportTest','campus.timetable.TimetableEditorTest','campus.ui.ScheduleEntryWhiteBoxTest','campus.ui.CalendarDeadlineTest','campus.ui.WorkspaceMaterialsTest','campus.ui.WorkspaceLayoutTest','campus.ui.PlaceLinkingTest','campus.ui.TimeReminderTest','campus.ui.WeekBarRegressionTest','campus.ui.RouteTimingRegressionTest','campus.AppPathsTest','campus.model.SemesterModelTest','campus.folder.SemesterFolderTest','campus.folder.MaterialsRootTest','campus.timetable.SemesterUiTest','campus.timetable.CourseIntegrationTest','campus.timetable.PlannerCourseUiTest','campus.places.PlaceSearchServiceTest','campus.ui.SearchDetailUiTest','campus.folder.EmptyFolderIntegrationTest','campus.ui.TaskCategoryTest','campus.ui.PlannerTimeGridTest')) {
    $headless = if ($suite -in @('campus.timetable.TimetableEditorTest','campus.ui.ScheduleEntryWhiteBoxTest','campus.ui.WorkspaceMaterialsTest','campus.ui.WorkspaceLayoutTest','campus.ui.PlaceLinkingTest','campus.timetable.SemesterUiTest','campus.timetable.PlannerCourseUiTest','campus.ui.SearchDetailUiTest','campus.folder.EmptyFolderIntegrationTest','campus.ui.TaskCategoryTest','campus.ui.PlannerTimeGridTest','campus.folder.MaterialsRootTest')) { 'false' } else { 'true' }
    & $runtime ('-Djava.awt.headless=' + $headless) -cp $outputDir $suite $map (Join-Path $outputDir 'test-state.xml') 2>&1 | Tee-Object -FilePath (Join-Path $outputDir ($suite + '.log'))
    if ($LASTEXITCODE -ne 0) { $failures++ }
}
Write-Host ('QA logs: ' + $outputDir)
if ($failures -gt 0) { Write-Error ($failures.ToString() + ' test suites failed'); exit 1 }
Write-Host 'All white-box QA suites passed.'
