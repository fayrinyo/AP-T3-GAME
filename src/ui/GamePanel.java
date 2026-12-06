package ui;

import audio.SoundEngine;
import game.Player;
import game.TerminalJumpGame;
import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import javax.swing.*;
import patrol.PatrolState;
import patrol.ProfessorType;
import patrol.TeacherPatrolSystem;
import world.FemaleAppearance;
import world.NormalPlatform;
import world.Platform;
import world.PlatformGenerator;


public class GamePanel extends JPanel implements Runnable {
    enum PostClearPhase {
        NONE,
        PROFESSOR_REGISTRATION,
        TEACHING_COMPLETE
    }

    private final int width;
    private final int height;

    private final int phoneScreenX;
    private final int phoneScreenY;
    private final int phoneScreenW = 390;
    private final int phoneScreenH = 680;

    private final Rectangle menuRoadmapBtn;
    private final Rectangle menuStartBtn;
    private final Rectangle menuHelpBtn;

    private StartMenuTab activeMenuTab = StartMenuTab.CURRICULUM_ROADMAP;
    private int hoveredButtonId = -1;

    private final Player player;
    private final PlatformGenerator generator;
    private final TeacherPatrolSystem patrolSystem;
    private final List<Platform> platforms = new ArrayList<>();
    private final List<BreakShard> breakShards = new ArrayList<>();

    private int cameraY = 0;
    private double startY;
    private double maxAltitude = 0;
    private int clearedStages = 0;

    private PostClearPhase postClearPhase = PostClearPhase.NONE;

    private final JTextField nameField = new JTextField("서연", 10);
    private final JTextField courseField = new JTextField("소프트웨어공학", 12);
    private FemaleAppearance selectedAppearance = FemaleAppearance.STYLE_1;
    private final Rectangle[] appearanceRects = new Rectangle[FemaleAppearance.values().length];
    private final Rectangle registerSubmitBtn;
    private String registeredProfName = "서연";
    private String registeredCourseName = "소프트웨어공학";
    private String registrationError = "";

    private boolean stageTransitionActive = false;
    private double stageTransitionTimer = 0.0;
    private final double stageTransitionDuration = 2.0;
    private String stagePassHeadline = "";
    private String stagePassSubtext = "";
    private ProfessorType pendingNextProf = null;
    private boolean pendingRegistration = false;

    private boolean gameStarted = false;
    private boolean gameOver = false;
    private boolean caughtByProfessor = false;
    private boolean disguiseMode = false;

    private boolean leftPressed = false;
    private boolean rightPressed = false;

    private volatile boolean running = false;
    private Thread gameThread;
    private double animClock = 0.0;

    private final Font hudFont = new Font("Monospaced", Font.PLAIN, 11);
    private final Font boldHudFont = new Font("Monospaced", Font.BOLD, 11);

    public GamePanel(int width, int height) {
        this.width = width;
        this.height = height;

        this.phoneScreenX = 110;
        this.phoneScreenY = (height - phoneScreenH) / 2;

        int menuY = phoneScreenY + 108;
        int gap = 8;
        int btnW = (phoneScreenW - 28 - gap * 2) / 3;
        int btnH = 36;
        this.menuRoadmapBtn = new Rectangle(phoneScreenX + 14, menuY, btnW, btnH);
        this.menuStartBtn = new Rectangle(phoneScreenX + 14 + btnW + gap, menuY, btnW, btnH);
        this.menuHelpBtn = new Rectangle(phoneScreenX + 14 + (btnW + gap) * 2, menuY, btnW, btnH);

        int cardX = phoneScreenX + 14;
        int cardW = phoneScreenW - 28;
        int appGridTop = phoneScreenY + 266;
        int appGapX = 10;
        int appGapY = 10;
        int appW = (cardW - appGapX) / 2;
        int appH = 76;
        FemaleAppearance[] apps = FemaleAppearance.values();
        for (int i = 0; i < apps.length; i++) {
            int col = i % 2;
            int row = i / 2;
            appearanceRects[i] = new Rectangle(
                    cardX + col * (appW + appGapX),
                    appGridTop + row * (appH + appGapY),
                    appW,
                    appH
            );
        }
        this.registerSubmitBtn = new Rectangle(cardX, phoneScreenY + 562, cardW, 42);

        setLayout(null);
        setPreferredSize(new Dimension(width, height));
        setBackground(new Color(28, 32, 38));
        setFocusable(true);

        setupRegistrationInputs();

        this.player = new Player(phoneScreenW * 0.5, phoneScreenH - 110);
        this.generator = new PlatformGenerator(phoneScreenW);
        this.patrolSystem = new TeacherPatrolSystem();

        prepareWorld();
        setupListeners();
    }

    private void setupRegistrationInputs() {
        Font inputFont = new Font("SansSerif", Font.BOLD, 12);
        Color inputBg = new Color(24, 34, 30);
        Color inputFg = Color.WHITE;

        int fieldX = phoneScreenX + 98;
        int fieldW = 248;

        nameField.setFont(inputFont);
        nameField.setBackground(inputBg);
        nameField.setForeground(inputFg);
        nameField.setCaretColor(new Color(120, 255, 175));
        nameField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(95, 185, 135), 1),
                BorderFactory.createEmptyBorder(4, 8, 4, 8)
        ));
        nameField.setBounds(fieldX, phoneScreenY + 136, fieldW, 28);
        nameField.setVisible(false);
        add(nameField);

        courseField.setFont(inputFont);
        courseField.setBackground(inputBg);
        courseField.setForeground(inputFg);
        courseField.setCaretColor(new Color(120, 255, 175));
        courseField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(95, 185, 135), 1),
                BorderFactory.createEmptyBorder(4, 8, 4, 8)
        ));
        courseField.setBounds(fieldX, phoneScreenY + 174, fieldW, 28);
        courseField.setVisible(false);
        add(courseField);

        nameField.addActionListener(e -> submitProfessorRegistration());
        courseField.addActionListener(e -> submitProfessorRegistration());
    }

    private void syncRegistrationInputVisibility() {
        boolean showInputs = (postClearPhase == PostClearPhase.PROFESSOR_REGISTRATION) && !disguiseMode;
        nameField.setVisible(showInputs);
        courseField.setVisible(showInputs);
        revalidate();
        repaint();
    }

    private void submitProfessorRegistration() {
        String rawName = nameField.getText().trim();
        String rawCourse = courseField.getText().trim();
        if (rawName.isEmpty()) {
            registrationError = "교수님 이름을 입력해주세요!";
            SoundEngine.playWarningTick();
            repaint();
            return;
        }
        if (rawCourse.isEmpty()) {
            registrationError = "담당 수업 이름을 입력해주세요!";
            SoundEngine.playWarningTick();
            repaint();
            return;
        }

        registeredProfName = rawName;
        registeredCourseName = rawCourse;
        registrationError = "";
        postClearPhase = PostClearPhase.TEACHING_COMPLETE;
        leftPressed = false;
        rightPressed = false;
        syncRegistrationInputVisibility();
        SoundEngine.playStageClear();
        requestFocusInWindow();
        repaint();
    }

    private void setupListeners() {
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                Point pt = e.getPoint();

                if (postClearPhase == PostClearPhase.PROFESSOR_REGISTRATION && !disguiseMode) {
                    FemaleAppearance[] apps = FemaleAppearance.values();
                    for (int i = 0; i < apps.length; i++) {
                        if (appearanceRects[i].contains(pt)) {
                            selectedAppearance = apps[i];
                            registrationError = "";
                            SoundEngine.playJump();
                            repaint();
                            return;
                        }
                    }
                    if (registerSubmitBtn.contains(pt)) {
                        submitProfessorRegistration();
                        return;
                    }
                    return;
                }

                if (gameStarted || disguiseMode || postClearPhase != PostClearPhase.NONE) return;

                if (menuRoadmapBtn.contains(pt)) {
                    activeMenuTab = StartMenuTab.CURRICULUM_ROADMAP;
                    SoundEngine.playJump();
                    repaint();
                } else if (menuStartBtn.contains(pt)) {
                    SoundEngine.playJump();
                    startNewGame();
                } else if (menuHelpBtn.contains(pt)) {
                    activeMenuTab = StartMenuTab.HOW_TO_PLAY;
                    SoundEngine.playJump();
                    repaint();
                }
            }
        });

        addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                Point pt = e.getPoint();

                if (postClearPhase == PostClearPhase.PROFESSOR_REGISTRATION && !disguiseMode) {
                    boolean overClickable = registerSubmitBtn.contains(pt);
                    if (!overClickable) {
                        for (Rectangle r : appearanceRects) {
                            if (r.contains(pt)) {
                                overClickable = true;
                                break;
                            }
                        }
                    }
                    setCursor(Cursor.getPredefinedCursor(overClickable ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                    return;
                }

                if (!gameStarted && !disguiseMode && postClearPhase == PostClearPhase.NONE) {
                    int nextHover = -1;
                    if (menuRoadmapBtn.contains(pt)) nextHover = 0;
                    else if (menuStartBtn.contains(pt)) nextHover = 1;
                    else if (menuHelpBtn.contains(pt)) nextHover = 2;

                    if (nextHover != hoveredButtonId) {
                        hoveredButtonId = nextHover;
                        setCursor(Cursor.getPredefinedCursor(nextHover != -1 ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                        repaint();
                    }
                    return;
                }

                if (hoveredButtonId != -1) {
                    hoveredButtonId = -1;
                    setCursor(Cursor.getDefaultCursor());
                }

                if (gameStarted && !disguiseMode && !gameOver
                        && postClearPhase == PostClearPhase.NONE && !stageTransitionActive) {
                    double localX = e.getX() - phoneScreenX;
                    player.setMouseX(localX);
                }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (gameStarted && !disguiseMode && !gameOver
                        && postClearPhase == PostClearPhase.NONE && !stageTransitionActive) {
                    double localX = e.getX() - phoneScreenX;
                    player.setMouseX(localX);
                }
            }
        });

        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                int code = e.getKeyCode();
                if (code == KeyEvent.VK_M) {
                    SoundEngine.toggleMute();
                    repaint();
                    return;
                }

                if (code == KeyEvent.VK_R && (gameOver || postClearPhase == PostClearPhase.TEACHING_COMPLETE)) {
                    restartFromBeginning();
                    return;
                }

                if ((code == KeyEvent.VK_B || code == KeyEvent.VK_ESCAPE)
                        && !gameOver && postClearPhase != PostClearPhase.TEACHING_COMPLETE) {
                    disguiseMode = !disguiseMode;
                    leftPressed = false;
                    rightPressed = false;
                    hoveredButtonId = -1;
                    setCursor(Cursor.getDefaultCursor());
                    syncRegistrationInputVisibility();
                    SoundEngine.playDisguiseToggle(disguiseMode);
                    repaint();
                    return;
                }

                if (postClearPhase == PostClearPhase.PROFESSOR_REGISTRATION) {
                    return;
                }

                if (!gameStarted || disguiseMode || stageTransitionActive || gameOver) return;

                if (code == KeyEvent.VK_LEFT || code == KeyEvent.VK_A) {
                    leftPressed = true;
                    player.setKeyboardMode();
                } else if (code == KeyEvent.VK_RIGHT || code == KeyEvent.VK_D) {
                    rightPressed = true;
                    player.setKeyboardMode();
                } else if (code == KeyEvent.VK_SPACE || code == KeyEvent.VK_UP || code == KeyEvent.VK_W) {
                    if (player.getVy() > 150) {
                        player.jump();
                        SoundEngine.playJump();
                    }
                }
            }

            @Override
            public void keyReleased(KeyEvent e) {
                int code = e.getKeyCode();
                if (code == KeyEvent.VK_LEFT || code == KeyEvent.VK_A) {
                    leftPressed = false;
                } else if (code == KeyEvent.VK_RIGHT || code == KeyEvent.VK_D) {
                    rightPressed = false;
                }
            }
        });
    }

    private void prepareWorld() {
        platforms.clear();
        breakShards.clear();
        startY = phoneScreenH - 85;
        cameraY = 0;
        maxAltitude = 0.0;
        clearedStages = 0;

        stageTransitionActive = false;
        stageTransitionTimer = 0.0;
        stagePassHeadline = "";
        stagePassSubtext = "";
        pendingNextProf = null;
        pendingRegistration = false;
        postClearPhase = PostClearPhase.NONE;
        registrationError = "";

        gameOver = false;
        caughtByProfessor = false;
        disguiseMode = false;
        leftPressed = false;
        rightPressed = false;
        hoveredButtonId = -1;

        patrolSystem.setSelectedProf(ProfessorType.KIM_YONGMAN);
        patrolSystem.reset();
        syncRegistrationInputVisibility();

        player.x = phoneScreenW * 0.5;
        player.y = phoneScreenH - 115;
        player.targetMouseX = player.x;
        player.vx = 0.0;
        player.jump();

        NormalPlatform base = new NormalPlatform(phoneScreenW * 0.5 - 55, startY, 110, 16);
        platforms.add(base);

        generator.reset(startY);
        platforms.addAll(generator.generateAbove(-phoneScreenH * 2, 0, player.getMaxJumpHeight()));
    }

    public void startNewGame() {
        prepareWorld();
        gameStarted = true;
        setCursor(Cursor.getDefaultCursor());
        requestFocusInWindow();
        repaint();
    }

    public void restartFromBeginning() {
        prepareWorld();
        gameStarted = true;
        setCursor(Cursor.getDefaultCursor());
        SoundEngine.playJump();
        requestFocusInWindow();
        repaint();
    }

    public void startGameLoop() {
        if (running) return;
        running = true;
        gameThread = new Thread(this, "TerminalJumpLoopThread");
        gameThread.start();
    }

    @Override
    public void run() {
        long lastTime = System.nanoTime();
        final double targetFrameTime = 1.0 / 60.0;

        while (running) {
            long now = System.nanoTime();
            double dt = (now - lastTime) / 1_000_000_000.0;
            lastTime = now;

            if (dt > 0.05) {
                dt = 0.05;
            }
            animClock += dt;

            try {
                if (stageTransitionActive) {
                    updateStageTransition(dt);
                    updateShards(dt);
                } else if (gameStarted && !gameOver && postClearPhase == PostClearPhase.NONE) {
                    double difficulty = generator.calculateDifficulty(maxAltitude);
                    boolean caughtGameOver = patrolSystem.update(dt, disguiseMode, difficulty);
                    if (caughtGameOver) {
                        caughtByProfessor = true;
                        gameOver = true;
                        leftPressed = false;
                        rightPressed = false;
                    } else if (!disguiseMode) {
                        updateGame(dt);
                    }
                } else {
                    updateShards(dt);
                }
            } catch (Exception ex) {
                System.err.println("[WARN] Frame update caught exception: " + ex.getMessage());
            }

            repaint();

            long elapsedNanos = System.nanoTime() - now;
            long sleepMillis = Math.max(1L, (long) ((targetFrameTime * 1_000_000_000.0 - elapsedNanos) / 1_000_000.0));
            try {
                Thread.sleep(sleepMillis);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                running = false;
            }
        }
    }

    private void updateShards(double dt) {
        Iterator<BreakShard> shardIt = breakShards.iterator();
        while (shardIt.hasNext()) {
            BreakShard s = shardIt.next();
            s.update(dt);
            if (s.isExpired()) {
                shardIt.remove();
            }
        }
    }

    private void updateStageTransition(double dt) {
        stageTransitionTimer -= dt;
        if (stageTransitionTimer <= 0.0) {
            stageTransitionActive = false;
            stageTransitionTimer = 0.0;

            if (pendingRegistration) {
                postClearPhase = PostClearPhase.PROFESSOR_REGISTRATION;
                leftPressed = false;
                rightPressed = false;
                patrolSystem.resetCycleKeepingScore();
                syncRegistrationInputVisibility();
            } else if (pendingNextProf != null) {
                patrolSystem.setSelectedProf(pendingNextProf);
                patrolSystem.resetCycleKeepingScore();
                player.vy = -660.0;
            }
            pendingNextProf = null;
            pendingRegistration = false;
        }
    }

    private void beginStageTransition(int passedStageNum, ProfessorType nextProf, boolean goToRegistration) {
        clearedStages = passedStageNum;
        stageTransitionActive = true;
        stageTransitionTimer = stageTransitionDuration;
        leftPressed = false;
        rightPressed = false;
        patrolSystem.resetCycleKeepingScore();

        stagePassHeadline = passedStageNum + "단계를 통과하였습니다!";
        if (goToRegistration) {
            stagePassSubtext = "3단계 완료! 교수 등록 페이지로 이동합니다!";
            pendingNextProf = null;
            pendingRegistration = true;
        } else {
            stagePassSubtext = "다음 교수님의 수업으로 넘어갑니다! (" + nextProf.name + ")";
            pendingNextProf = nextProf;
            pendingRegistration = false;
        }
        SoundEngine.playStageClear();
    }

    private void checkStageProgression() {
        if (stageTransitionActive) return;

        ProfessorType currentProf = patrolSystem.getSelectedProf();
        if (maxAltitude >= currentProf.targetAltitude) {
            if (currentProf == ProfessorType.KIM_YONGMAN) {
                beginStageTransition(1, ProfessorType.KIM_YEONJUN, false);
            } else if (currentProf == ProfessorType.KIM_YEONJUN) {
                beginStageTransition(2, ProfessorType.MOON_JIYOUNG, false);
            } else if (currentProf == ProfessorType.MOON_JIYOUNG) {
                beginStageTransition(3, null, true);
            }
        }
    }

    private void updateGame(double dt) {
        double prevY = player.getY();
        player.update(dt, leftPressed, rightPressed, phoneScreenW);
        double currY = player.getY();

        if (player.getVy() > 0) {
            double footPrev = prevY + player.getRadius();
            double footCurr = currY + player.getRadius();

            for (Platform p : platforms) {
                if (p.isDestroyed()) continue;

                double pTop = p.getY();
                double pLeft = p.getX();
                double pRight = p.getX() + p.getWidth();

                boolean withinX = (player.getX() + player.getRadius() * 0.65) >= pLeft
                        && (player.getX() - player.getRadius() * 0.65) <= pRight;
                boolean crossedTop = footPrev <= pTop + 6.0 && footCurr >= pTop;

                if (withinX && crossedTop) {
                    player.y = pTop - player.getRadius();
                    p.onLand(player, breakShards);
                    break;
                }
            }
        }

        Iterator<Platform> it = platforms.iterator();
        while (it.hasNext()) {
            Platform p = it.next();
            p.update(dt, breakShards);
            if (p.isDestroyed() || p.getY() > cameraY + phoneScreenH + 90) {
                it.remove();
            }
        }

        updateShards(dt);

        int thresholdScreenY = (int) (phoneScreenH * 0.36);
        int playerScreenY = (int) Math.round(player.getY() - cameraY);
        if (playerScreenY < thresholdScreenY) {
            cameraY = (int) Math.round(player.getY() - thresholdScreenY);
        }

        double currentAltitude = Math.max(0.0, (startY - player.getY()) / 10.0);
        if (currentAltitude > maxAltitude) {
            maxAltitude = currentAltitude;
            checkStageProgression();
            if (stageTransitionActive || postClearPhase != PostClearPhase.NONE) {
                return;
            }
        }

        if (generator.getHighestGeneratedY() > cameraY - phoneScreenH) {
            platforms.addAll(
                    generator.generateAbove(cameraY - phoneScreenH * 2, maxAltitude, player.getMaxJumpHeight())
            );
        }

        if (player.getY() - player.getRadius() > cameraY + phoneScreenH + 10) {
            gameOver = true;
            leftPressed = false;
            rightPressed = false;
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g;
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        drawRoomAndDeskBackground(g2);

        if (!gameOver) {
            if (postClearPhase == PostClearPhase.TEACHING_COMPLETE) {
                selectedAppearance.drawFullProfessorAtBoard(
                        g2, width - 190, height - 305, animClock, registeredProfName, registeredCourseName
                );
            } else if (postClearPhase == PostClearPhase.PROFESSOR_REGISTRATION) {
                selectedAppearance.drawFullProfessorAtBoard(
                        g2, width - 190, height - 305, animClock,
                        nameField.getText().trim().isEmpty() ? "신임" : nameField.getText().trim(),
                        courseField.getText().trim().isEmpty() ? "신규 개설 과목" : courseField.getText().trim()
                );
            } else {
                patrolSystem.drawTeacherAtBoard(g2, width - 190, height - 305, disguiseMode, animClock);
            }
        }

        drawPhoneFrame(g2);

        Shape oldClip = g2.getClip();
        g2.setClip(phoneScreenX, phoneScreenY, phoneScreenW, phoneScreenH);

        if (postClearPhase == PostClearPhase.TEACHING_COMPLETE) {
            drawTeachingCompletePhoneScreen(g2);
        } else if (postClearPhase == PostClearPhase.PROFESSOR_REGISTRATION && !disguiseMode) {
            drawProfessorRegistrationScreen(g2);
        } else if (disguiseMode && !caughtByProfessor) {
            drawPhoneWorkDisguiseScreen(g2);
        } else if (!gameStarted) {
            drawPhoneStartScreen(g2);
        } else {
            drawPhoneTerminalGameScreen(g2);
            if (stageTransitionActive && !caughtByProfessor) {
                drawStageTransitionOverlay(g2);
            }
        }

        g2.setClip(oldClip);

        drawOuterTopHud(g2);

        if (gameOver && caughtByProfessor) {
            patrolSystem.drawProfessorFaceCloseUp(g2, width, height, animClock);
            drawCaughtRestartBox(g2);
        }
    }

    private void drawProfessorRegistrationScreen(Graphics2D g2) {
        g2.setColor(new Color(14, 22, 26));
        g2.fillRect(phoneScreenX, phoneScreenY, phoneScreenW, phoneScreenH);

        g2.setColor(new Color(28, 44, 52));
        g2.fillRect(phoneScreenX, phoneScreenY, phoneScreenW, 28);
        g2.setFont(boldHudFont);
        g2.setColor(new Color(130, 255, 190));
        g2.drawString("DONGDUK WOMEN'S UNIVERSITY", phoneScreenX + 14, phoneScreenY + 18);

        g2.setFont(new Font("SansSerif", Font.BOLD, 16));
        g2.setColor(new Color(255, 225, 115));
        g2.drawString("신임 교수 등록 및 강의 개설", phoneScreenX + 16, phoneScreenY + 56);

        g2.setFont(new Font("SansSerif", Font.PLAIN, 12));
        g2.setColor(new Color(205, 225, 220));
        g2.drawString("이름, 스타일, 수업 이름을 입력하고 강의를 시작하세요.", phoneScreenX + 16, phoneScreenY + 78);

        g2.setColor(new Color(20, 30, 34));
        g2.fillRoundRect(phoneScreenX + 14, phoneScreenY + 94, phoneScreenW - 28, 122, 10, 10);
        g2.setColor(new Color(65, 105, 95));
        g2.drawRoundRect(phoneScreenX + 14, phoneScreenY + 94, phoneScreenW - 28, 122, 10, 10);

        g2.setFont(new Font("SansSerif", Font.BOLD, 12));
        g2.setColor(new Color(130, 255, 180));
        g2.drawString("• 교수 정보 입력", phoneScreenX + 24, phoneScreenY + 116);

        g2.setColor(Color.WHITE);
        g2.drawString("교수 이름", phoneScreenX + 24, phoneScreenY + 154);
        g2.drawString("수업 이름", phoneScreenX + 24, phoneScreenY + 192);

        g2.setFont(new Font("SansSerif", Font.BOLD, 12));
        g2.setColor(new Color(255, 215, 115));
        g2.drawString("• 교수 스타일 선택 (4개 중 1개 선택)", phoneScreenX + 16, phoneScreenY + 250);

        FemaleAppearance[] apps = FemaleAppearance.values();
        Shape prevClip = g2.getClip();
        for (int i = 0; i < apps.length; i++) {
            Rectangle r = appearanceRects[i];
            boolean chosen = (apps[i] == selectedAppearance);
            g2.setColor(chosen ? new Color(32, 68, 56) : new Color(20, 28, 32));
            g2.fillRoundRect(r.x, r.y, r.width, r.height, 10, 10);
            g2.setColor(chosen ? new Color(120, 255, 175) : new Color(65, 85, 92));
            g2.setStroke(new BasicStroke(chosen ? 2.2f : 1.3f));
            g2.drawRoundRect(r.x, r.y, r.width, r.height, 10, 10);

            g2.setClip(r.x + 2, r.y + 2, r.width - 4, r.height - 4);
            apps[i].drawHead(g2, r.x + r.width / 2, r.y + r.height / 2 + 2, 0.96);
            g2.setClip(prevClip);
        }

        if (!registrationError.isEmpty()) {
            g2.setFont(new Font("SansSerif", Font.BOLD, 12));
            g2.setColor(new Color(255, 115, 115));
            g2.drawString(registrationError, phoneScreenX + 18, registerSubmitBtn.y - 12);
        }

        g2.setColor(new Color(24, 145, 84));
        g2.fillRoundRect(registerSubmitBtn.x, registerSubmitBtn.y, registerSubmitBtn.width, registerSubmitBtn.height, 10, 10);
        g2.setColor(new Color(140, 255, 185));
        g2.setStroke(new BasicStroke(2.0f));
        g2.drawRoundRect(registerSubmitBtn.x, registerSubmitBtn.y, registerSubmitBtn.width, registerSubmitBtn.height, 10, 10);

        g2.setFont(new Font("SansSerif", Font.BOLD, 14));
        g2.setColor(Color.WHITE);
        String btnLabel = "교수 등록 완료 & 수업 시작";
        int bw = g2.getFontMetrics().stringWidth(btnLabel);
        g2.drawString(btnLabel, registerSubmitBtn.x + (registerSubmitBtn.width - bw) / 2, registerSubmitBtn.y + 26);
    }

    private void drawTeachingCompletePhoneScreen(Graphics2D g2) {
        g2.setColor(new Color(14, 22, 36));
        g2.fillRect(phoneScreenX, phoneScreenY, phoneScreenW, phoneScreenH);

        g2.setColor(new Color(28, 42, 68));
        g2.fillRect(phoneScreenX, phoneScreenY, phoneScreenW, 30);
        g2.setFont(boldHudFont);
        g2.setColor(new Color(255, 215, 90));
        g2.drawString("DONGDUK WOMEN'S UNIVERSITY - LECTURE", phoneScreenX + 14, phoneScreenY + 19);

        selectedAppearance.drawHead(g2, phoneScreenX + phoneScreenW / 2, phoneScreenY + 116, 2.0);

        g2.setFont(new Font("SansSerif", Font.BOLD, 15));
        g2.setColor(new Color(255, 225, 110));
        int w1 = g2.getFontMetrics().stringWidth(TerminalJumpGame.GRADUATED_TITLE);
        g2.drawString(TerminalJumpGame.GRADUATED_TITLE, phoneScreenX + (phoneScreenW - w1) / 2, phoneScreenY + 206);

        g2.setFont(new Font("SansSerif", Font.BOLD, 14));
        g2.setColor(new Color(135, 255, 185));
        String profLine = registeredProfName + " 교수님 · <" + registeredCourseName + "> 수업 진행 중";
        int w2 = g2.getFontMetrics().stringWidth(profLine);
        g2.drawString(profLine, phoneScreenX + (phoneScreenW - w2) / 2, phoneScreenY + 234);

        int boxX = phoneScreenX + 20;
        int boxY = phoneScreenY + 260;
        int boxW = phoneScreenW - 40;
        int boxH = 225;

        g2.setColor(new Color(20, 32, 52));
        g2.fillRoundRect(boxX, boxY, boxW, boxH, 12, 12);
        g2.setColor(new Color(255, 205, 80));
        g2.setStroke(new BasicStroke(1.6f));
        g2.drawRoundRect(boxX, boxY, boxW, boxH, 12, 12);

        g2.setFont(new Font("SansSerif", Font.BOLD, 12));
        g2.setColor(new Color(120, 255, 175));
        g2.drawString("✓ 1단계 [쉬움] 김용만 교수님 통과 (3,000m)", boxX + 14, boxY + 32);
        g2.drawString("✓ 2단계 [중간] 김연준 교수님 통과 (6,700m)", boxX + 14, boxY + 58);
        g2.drawString("✓ 3단계 [어려움] 문지영 교수님 통과 (9,000m)", boxX + 14, boxY + 84);

        g2.setFont(new Font("SansSerif", Font.PLAIN, 12));
        g2.setColor(Color.WHITE);
        g2.drawString("담당 교수 : " + registeredProfName + " 교수", boxX + 14, boxY + 124);
        g2.drawString("개설 수업 : " + registeredCourseName, boxX + 14, boxY + 148);
        g2.drawString(String.format("최종 고도 : %,.1f m  |  눈치 회피 : %d회",
                maxAltitude, patrolSystem.getDodgeCount()), boxX + 14, boxY + 174);

        g2.setFont(new Font("SansSerif", Font.BOLD, 12));
        g2.setColor(new Color(255, 220, 120));
        g2.drawString("게임 종료! 교단에서 학생들을 가르치는 중입니다.", boxX + 14, boxY + 204);

        g2.setFont(new Font("SansSerif", Font.BOLD, 13));
        g2.setColor(new Color(130, 255, 180));
        String retry = "[R] 키를 눌러 1단계부터 다시 시작";
        int wr = g2.getFontMetrics().stringWidth(retry);
        g2.drawString(retry, phoneScreenX + (phoneScreenW - wr) / 2, phoneScreenY + 545);
    }

    private void drawStageTransitionOverlay(Graphics2D g2) {
        g2.setColor(new Color(8, 16, 14, 225));
        g2.fillRect(phoneScreenX, phoneScreenY, phoneScreenW, phoneScreenH);

        int boxW = phoneScreenW - 36;
        int boxH = 220;
        int bx = phoneScreenX + 18;
        int by = phoneScreenY + (phoneScreenH - boxH) / 2;

        g2.setColor(new Color(18, 30, 26));
        g2.fillRoundRect(bx, by, boxW, boxH, 16, 16);
        g2.setColor(new Color(95, 255, 175));
        g2.setStroke(new BasicStroke(2.2f));
        g2.drawRoundRect(bx, by, boxW, boxH, 16, 16);

        g2.setFont(new Font("Monospaced", Font.BOLD, 12));
        g2.setColor(new Color(130, 255, 185));
        String badge = "STAGE CLEAR (" + clearedStages + "/3)";
        int bw = g2.getFontMetrics().stringWidth(badge);
        g2.drawString(badge, bx + (boxW - bw) / 2, by + 36);

        g2.setFont(new Font("SansSerif", Font.BOLD, 19));
        g2.setColor(Color.WHITE);
        int hw = g2.getFontMetrics().stringWidth(stagePassHeadline);
        g2.drawString(stagePassHeadline, bx + (boxW - hw) / 2, by + 84);

        g2.setFont(new Font("SansSerif", Font.BOLD, 13));
        g2.setColor(new Color(255, 220, 110));
        int sw = g2.getFontMetrics().stringWidth(stagePassSubtext);
        g2.drawString(stagePassSubtext, bx + (boxW - sw) / 2, by + 124);

        double ratio = Math.max(0.0, Math.min(1.0, stageTransitionTimer / stageTransitionDuration));
        int barW = boxW - 48;
        int barX = bx + 24;
        int barY = by + 162;

        g2.setColor(new Color(35, 52, 45));
        g2.fillRoundRect(barX, barY, barW, 10, 6, 6);
        g2.setColor(new Color(80, 245, 160));
        g2.fillRoundRect(barX, barY, (int) Math.round(barW * ratio), 10, 6, 6);

        g2.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g2.setColor(new Color(185, 215, 200));
        String waitMsg = "잠시 후 자동으로 다음 화면으로 이동합니다...";
        int ww = g2.getFontMetrics().stringWidth(waitMsg);
        g2.drawString(waitMsg, bx + (boxW - ww) / 2, by + 194);
    }

    private void drawPhoneStartScreen(Graphics2D g2) {
        g2.setColor(new Color(10, 14, 13));
        g2.fillRect(phoneScreenX, phoneScreenY, phoneScreenW, phoneScreenH);

        g2.setColor(new Color(22, 28, 25));
        g2.fillRect(phoneScreenX, phoneScreenY, phoneScreenW, 28);
        g2.setFont(boldHudFont);
        g2.setColor(new Color(110, 255, 165));
        g2.drawString("BECOME A PROFESSOR! - EASY -> MID -> HARD", phoneScreenX + 14, phoneScreenY + 18);

        g2.setFont(new Font("SansSerif", Font.BOLD, 16));
        g2.setColor(Color.WHITE);
        g2.drawString(TerminalJumpGame.GAME_TITLE, phoneScreenX + 16, phoneScreenY + 60);

        g2.setFont(new Font("SansSerif", Font.PLAIN, 12));
        g2.setColor(new Color(165, 220, 185));
        g2.drawString("쉬움 → 중간 → 어려움 순서로 정복하고 교단에 서세요.", phoneScreenX + 16, phoneScreenY + 84);

        drawMenuButton(g2, menuRoadmapBtn, "커리큘럼", activeMenuTab == StartMenuTab.CURRICULUM_ROADMAP, hoveredButtonId == 0, false);
        drawMenuButton(g2, menuStartBtn, "게임 시작", false, hoveredButtonId == 1, true);
        drawMenuButton(g2, menuHelpBtn, "게임 방법", activeMenuTab == StartMenuTab.HOW_TO_PLAY, hoveredButtonId == 2, false);

        if (activeMenuTab == StartMenuTab.CURRICULUM_ROADMAP) {
            drawCurriculumRoadmapPanel(g2);
        } else {
            drawHowToPlayPanel(g2);
        }
    }

    private void drawMenuButton(Graphics2D g2, Rectangle rect, String text, boolean active, boolean hovered, boolean primary) {
        Color bg;
        Color border;
        if (primary) {
            bg = hovered ? new Color(36, 180, 102) : new Color(22, 132, 74);
            border = new Color(135, 255, 185);
        } else if (active) {
            bg = new Color(34, 62, 48);
            border = new Color(105, 245, 165);
        } else {
            bg = hovered ? new Color(28, 38, 34) : new Color(18, 24, 21);
            border = new Color(65, 90, 78);
        }

        g2.setColor(bg);
        g2.fillRoundRect(rect.x, rect.y, rect.width, rect.height, 8, 8);
        g2.setColor(border);
        g2.setStroke(new BasicStroke(primary || active ? 1.8f : 1.2f));
        g2.drawRoundRect(rect.x, rect.y, rect.width, rect.height, 8, 8);

        g2.setFont(new Font("SansSerif", Font.BOLD, 12));
        g2.setColor(Color.WHITE);
        FontMetrics fm = g2.getFontMetrics();
        int tx = rect.x + (rect.width - fm.stringWidth(text)) / 2;
        int ty = rect.y + ((rect.height - fm.getHeight()) / 2) + fm.getAscent();
        g2.drawString(text, tx, ty);
    }

    private void drawCurriculumRoadmapPanel(Graphics2D g2) {
        g2.setFont(new Font("SansSerif", Font.BOLD, 13));
        g2.setColor(new Color(120, 255, 175));
        g2.drawString("승급 로드맵 (쉬움 → 중간 → 어려움 → 교수 등록):", phoneScreenX + 16, phoneScreenY + 170);

        ProfessorType[] profs = ProfessorType.values();
        Shape prevClip = g2.getClip();

        for (int i = 0; i < profs.length; i++) {
            ProfessorType prof = profs[i];
            int cardX = phoneScreenX + 14;
            int cardY = phoneScreenY + 184 + i * 106;
            int cardW = phoneScreenW - 28;
            int cardH = 94;

            g2.setColor(new Color(16, 22, 19));
            g2.fillRoundRect(cardX, cardY, cardW, cardH, 10, 10);
            g2.setColor(new Color(65, 110, 86));
            g2.setStroke(new BasicStroke(1.4f));
            g2.drawRoundRect(cardX, cardY, cardW, cardH, 10, 10);

            ProfessorType prev = patrolSystem.getSelectedProf();
            patrolSystem.setSelectedProf(prof);
            patrolSystem.drawProfessorHead(g2, cardX + 36, cardY + 47, 0.92, false);
            patrolSystem.setSelectedProf(prev);

            int textAreaX = cardX + 70;
            int textAreaW = cardW - 80;
            g2.setClip(textAreaX, cardY + 4, textAreaW, cardH - 8);

            g2.setFont(new Font("SansSerif", Font.BOLD, 13));
            g2.setColor(Color.WHITE);
            g2.drawString(prof.stageNumber + "단계 [" + prof.difficultyLabel + "] " + prof.name, textAreaX, cardY + 32);

            g2.setFont(new Font("SansSerif", Font.PLAIN, 11));
            g2.setColor(new Color(185, 225, 200));
            g2.drawString(prof.trait, textAreaX, cardY + 55);

            g2.setFont(new Font("SansSerif", Font.BOLD, 11));
            g2.setColor(new Color(125, 255, 175));
            g2.drawString(String.format("통과 목표 고도: %,.0fm", prof.targetAltitude), textAreaX, cardY + 77);

            g2.setClip(prevClip);
        }

        int goalY = phoneScreenY + 506;
        g2.setColor(new Color(28, 38, 56));
        g2.fillRoundRect(phoneScreenX + 14, goalY, phoneScreenW - 28, 54, 10, 10);
        g2.setColor(new Color(255, 210, 85));
        g2.drawRoundRect(phoneScreenX + 14, goalY, phoneScreenW - 28, 54, 10, 10);
        g2.setFont(new Font("SansSerif", Font.BOLD, 12));
        g2.setColor(new Color(255, 220, 105));
        g2.drawString("최종 목표: 3단계(9,000m) 통과 후 교수 등록 & 수업 시작!", phoneScreenX + 24, goalY + 23);
        g2.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g2.setColor(Color.WHITE);
        g2.drawString("실패 시 [R] 키로 1단계(쉬움 · 김용만 교수님)부터 재시작합니다.", phoneScreenX + 24, goalY + 42);
    }

    private void drawHowToPlayPanel(Graphics2D g2) {
        int cardX = phoneScreenX + 18;
        int cardY = phoneScreenY + 158;
        int cardW = phoneScreenW - 36;
        int cardH = 445;

        g2.setColor(new Color(18, 25, 22));
        g2.fillRoundRect(cardX, cardY, cardW, cardH, 12, 12);
        g2.setColor(new Color(55, 95, 72));
        g2.setStroke(new BasicStroke(1.5f));
        g2.drawRoundRect(cardX, cardY, cardW, cardH, 12, 12);

        int tx = cardX + 14;
        int y = cardY + 28;

        g2.setFont(new Font("SansSerif", Font.BOLD, 13));
        g2.setColor(new Color(110, 255, 165));
        g2.drawString("[1] 조작 & 사운드", tx, y);
        y += 20;

        g2.setFont(new Font("SansSerif", Font.PLAIN, 12));
        g2.setColor(new Color(225, 235, 230));
        g2.drawString("• 마우스 이동 또는 A/D, ←/→ 키로 커서 좌우 이동", tx, y);
        y += 18;
        g2.drawString("• 발판 착지 시 자동 점프 (낙하 중 Space/↑ 보조 점프)", tx, y);
        y += 18;
        g2.drawString("• [M] 키를 누르면 효과음 음소거 ON/OFF 가능", tx, y);
        y += 30;

        g2.setFont(new Font("SansSerif", Font.BOLD, 13));
        g2.setColor(new Color(110, 255, 165));
        g2.drawString("[2] 네모 발판 종류", tx, y);
        y += 20;

        g2.setFont(new Font("SansSerif", Font.PLAIN, 12));
        g2.setColor(new Color(120, 255, 170));
        g2.drawString("• 초록 네모(일반): 밟아도 유지되는 기본 발판", tx, y);
        y += 18;
        g2.setColor(new Color(255, 195, 95));
        g2.drawString("• 금 간 주황 네모(일회용): 밟으면 파편으로 깨짐", tx, y);
        y += 18;
        g2.setColor(new Color(140, 235, 245));
        g2.drawString("• 청록/빨강 네모(한시적): 밟은 뒤 시간 지나면 깨짐", tx, y);
        y += 30;

        g2.setFont(new Font("SansSerif", Font.BOLD, 13));
        g2.setColor(new Color(255, 195, 85));
        g2.drawString("[3] 교수님 뒤돌아보기 & 공부하는 척", tx, y);
        y += 20;

        g2.setFont(new Font("SansSerif", Font.PLAIN, 12));
        g2.setColor(new Color(225, 235, 230));
        g2.drawString("• 칠판 판서 중인 교수님이 고개를 갸웃하며 경고음 발생", tx, y);
        y += 18;
        g2.drawString("• 뒤돌아보기 전에 [B] 또는 [ESC]로 강의 자료 화면 전환!", tx, y);
        y += 18;
        g2.drawString("• 게임 화면 채로 뒤돌아보면 교수님 얼굴 등장 + 게임종료", tx, y);
        y += 18;
        g2.drawString("• 교수님이 다시 칠판으로 돌아서면 [B]/[ESC]로 복귀", tx, y);
    }

    private void drawCaughtRestartBox(Graphics2D g2) {
        int boxW = 490;
        int boxH = 112;
        int bx = (width - boxW) / 2;
        int by = height - 155;

        g2.setColor(new Color(20, 14, 16, 235));
        g2.fillRoundRect(bx, by, boxW, boxH, 14, 14);
        g2.setColor(new Color(255, 95, 95));
        g2.setStroke(new BasicStroke(2.0f));
        g2.drawRoundRect(bx, by, boxW, boxH, 14, 14);

        g2.setFont(new Font("Monospaced", Font.BOLD, 14));
        g2.setColor(Color.WHITE);
        g2.drawString(String.format("GAME OVER | Altitude: %,.1fm | Cleared: %d/3",
                maxAltitude, clearedStages), bx + 20, by + 38);

        g2.setColor(new Color(120, 255, 175));
        g2.drawString("Press [R] to restart immediately from Stage 1", bx + 20, by + 74);
    }

    private void drawRoomAndDeskBackground(Graphics2D g2) {
        g2.setColor(new Color(34, 39, 47));
        g2.fillRect(0, 0, width, height - 120);

        int boardX = 545;
        int boardY = 72;
        int boardW = 395;
        int boardH = 265;
        g2.setColor(new Color(24, 52, 40));
        g2.fillRoundRect(boardX, boardY, boardW, boardH, 12, 12);
        g2.setColor(new Color(128, 92, 58));
        g2.setStroke(new BasicStroke(5.0f));
        g2.drawRoundRect(boardX, boardY, boardW, boardH, 12, 12);

        if (postClearPhase == PostClearPhase.TEACHING_COMPLETE) {
            g2.setFont(new Font("SansSerif", Font.BOLD, 16));
            g2.setColor(new Color(255, 225, 110));
            g2.drawString(registeredCourseName + " 🎓", boardX + 20, boardY + 34);
            g2.setFont(new Font("Monospaced", Font.PLAIN, 12));
            g2.setColor(new Color(195, 245, 215));
            g2.drawString("public class " + sanitizeClassName(registeredCourseName) + " {", boardX + 20, boardY + 68);
            g2.drawString("    public void lecture() { /* TEACHING NOW */ }", boardX + 20, boardY + 94);
            g2.setFont(new Font("SansSerif", Font.PLAIN, 12));
            g2.drawString("담당 교수: " + registeredProfName + " 교수님 (전 과목 수료 완료)", boardX + 20, boardY + 128);
        } else if (postClearPhase == PostClearPhase.PROFESSOR_REGISTRATION) {
            String previewName = nameField.getText().trim().isEmpty() ? "신임" : nameField.getText().trim();
            String previewCourse = courseField.getText().trim().isEmpty() ? "교수 등록 대기 중" : courseField.getText().trim();
            g2.setFont(new Font("SansSerif", Font.BOLD, 16));
            g2.setColor(new Color(255, 225, 110));
            g2.drawString(previewCourse, boardX + 20, boardY + 34);
            g2.setFont(new Font("Monospaced", Font.PLAIN, 12));
            g2.setColor(new Color(195, 245, 215));
            g2.drawString("// 신임 교수 임용 및 개설 과목 등록 중", boardX + 20, boardY + 68);
            g2.drawString("// DONGDUK WOMEN'S UNIVERSITY", boardX + 20, boardY + 94);
            g2.setFont(new Font("SansSerif", Font.PLAIN, 12));
            g2.drawString("예정 교수: " + previewName + " 교수님", boardX + 20, boardY + 128);
        } else {
            ProfessorType prof = patrolSystem.getSelectedProf();
            g2.setFont(new Font("SansSerif", Font.BOLD, 16));
            g2.setColor(new Color(210, 235, 220));
            g2.drawString(prof.boardTitle, boardX + 20, boardY + 34);
            g2.setFont(new Font("Monospaced", Font.PLAIN, 12));
            g2.setColor(new Color(175, 210, 190));
            g2.drawString(prof.boardLine1, boardX + 20, boardY + 68);
            g2.drawString(prof.boardLine2, boardX + 20, boardY + 94);
            g2.setFont(new Font("SansSerif", Font.PLAIN, 12));
            g2.drawString(String.format("담당: %s (%s · 목표 %,.0fm)",
                    prof.name, prof.difficultyLabel, prof.targetAltitude), boardX + 20, boardY + 128);
        }

        int deskY = height - 120;
        g2.setColor(new Color(92, 66, 44));
        g2.fillRect(0, deskY, width, 120);
        g2.setColor(new Color(118, 86, 58));
        g2.fillRect(0, deskY, width, 12);
        g2.setColor(new Color(55, 38, 25));
        g2.drawLine(0, deskY + 12, width, deskY + 12);
    }

    private String sanitizeClassName(String raw) {
        if (raw == null || raw.isBlank()) return "ProfessorLecture";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (Character.isJavaIdentifierPart(c)) {
                sb.append(c);
            }
        }
        if (sb.length() == 0 || !Character.isJavaIdentifierStart(sb.charAt(0))) {
            return "ProfessorLecture";
        }
        return sb.toString();
    }

    private void drawPhoneFrame(Graphics2D g2) {
        int bezelX = 16;
        int bezelTop = 44;
        int bezelBottom = 38;

        int frameX = phoneScreenX - bezelX;
        int frameY = phoneScreenY - bezelTop;
        int frameW = phoneScreenW + bezelX * 2;
        int frameH = phoneScreenH + bezelTop + bezelBottom;

        g2.setColor(new Color(0, 0, 0, 125));
        g2.fillRoundRect(frameX + 8, frameY + 10, frameW, frameH, 42, 42);

        g2.setColor(new Color(20, 22, 26));
        g2.fillRoundRect(frameX, frameY, frameW, frameH, 42, 42);
        g2.setColor(new Color(85, 92, 105));
        g2.setStroke(new BasicStroke(2.5f));
        g2.drawRoundRect(frameX, frameY, frameW, frameH, 42, 42);

        g2.setColor(new Color(55, 60, 68));
        g2.fillRoundRect(phoneScreenX + phoneScreenW / 2 - 28, frameY + 18, 56, 6, 3, 3);
        g2.setColor(new Color(35, 55, 85));
        g2.fillOval(phoneScreenX + phoneScreenW / 2 + 42, frameY + 16, 10, 10);

        g2.setColor(new Color(120, 128, 140));
        g2.fillRoundRect(phoneScreenX + phoneScreenW / 2 - 45, phoneScreenY + phoneScreenH + 16, 90, 5, 3, 3);
    }

    private void drawPhoneTerminalGameScreen(Graphics2D g2) {
        g2.setColor(new Color(10, 13, 12));
        g2.fillRect(phoneScreenX, phoneScreenY, phoneScreenW, phoneScreenH);

        g2.setColor(new Color(20, 30, 25));
        for (int y = phoneScreenY + 26; y < phoneScreenY + phoneScreenH; y += 26) {
            g2.drawLine(phoneScreenX, y, phoneScreenX + phoneScreenW - 22, y);
        }

        for (Platform p : platforms) {
            p.draw(g2, phoneScreenX, phoneScreenY, cameraY);
        }

        for (BreakShard s : breakShards) {
            s.draw(g2, phoneScreenX, phoneScreenY, cameraY);
        }

        drawPlayerCursor(g2);
        drawPhoneProgressBar(g2);
        drawPhoneTopBar(g2);

        if (gameOver && !caughtByProfessor) {
            drawPhoneGameOverOverlay(g2);
        }
    }

    private void drawPlayerCursor(Graphics2D g2) {
        int px = phoneScreenX + (int) Math.round(player.getX());
        int py = phoneScreenY + (int) Math.round(player.getY() - cameraY);
        int r = player.getRadius();

        g2.setColor(new Color(140, 255, 180, 45));
        g2.fillOval(px - r - 4, py - r - 4, (r + 4) * 2, (r + 4) * 2);

        g2.setColor(Color.WHITE);
        g2.setStroke(new BasicStroke(2.0f));
        g2.drawRect(px - r, py - r, r * 2, r * 2);

        g2.setColor(new Color(80, 255, 140));
        g2.fillRect(px - 2, py - 2, 5, 5);
        g2.drawLine(px - 4, py + r - 3, px + 4, py + r - 3);
    }

    private void drawPhoneProgressBar(Graphics2D g2) {
        int barX = phoneScreenX + phoneScreenW - 14;
        int barY = phoneScreenY + 32;
        int barW = 8;
        int barH = phoneScreenH - 46;

        g2.setColor(new Color(26, 36, 31));
        g2.fillRect(barX, barY, barW, barH);
        g2.setColor(new Color(70, 120, 90));
        g2.drawRect(barX, barY, barW, barH);

        double progress = Math.min(1.0, maxAltitude / ProfessorType.MOON_JIYOUNG.targetAltitude);
        int fillH = (int) Math.round(barH * progress);
        int fillY = barY + barH - fillH;

        g2.setColor(new Color(0, 230, 118));
        g2.fillRect(barX + 1, fillY, barW - 2, Math.max(0, fillH));

        g2.setColor(Color.WHITE);
        g2.fillRect(barX - 2, Math.max(barY, fillY - 2), barW + 4, 3);
    }

    private void drawPhoneTopBar(Graphics2D g2) {
        g2.setColor(new Color(22, 26, 24));
        g2.fillRect(phoneScreenX, phoneScreenY, phoneScreenW, 24);
        g2.setColor(new Color(55, 70, 62));
        g2.drawLine(phoneScreenX, phoneScreenY + 24, phoneScreenX + phoneScreenW, phoneScreenY + 24);

        ProfessorType prof = patrolSystem.getSelectedProf();
        g2.setFont(hudFont);
        g2.setColor(new Color(140, 255, 175));
        String status = String.format(
                "ALT:%7.1fm/%,.0fm | %d단계(%s)",
                maxAltitude,
                prof.targetAltitude,
                prof.stageNumber,
                prof.difficultyLabel
        );
        g2.drawString(status, phoneScreenX + 8, phoneScreenY + 16);
    }

    private void drawPhoneGameOverOverlay(Graphics2D g2) {
        g2.setColor(new Color(5, 8, 7, 210));
        g2.fillRect(phoneScreenX, phoneScreenY, phoneScreenW, phoneScreenH);

        int boxW = phoneScreenW - 44;
        int boxH = 180;
        int bx = phoneScreenX + 22;
        int by = phoneScreenY + (phoneScreenH - boxH) / 2;

        g2.setColor(new Color(18, 24, 21));
        g2.fillRect(bx, by, boxW, boxH);
        g2.setColor(new Color(255, 95, 95));
        g2.setStroke(new BasicStroke(2.0f));
        g2.drawRect(bx, by, boxW, boxH);

        g2.setFont(boldHudFont);
        g2.setColor(new Color(255, 115, 115));
        g2.drawString("FATAL ERROR: Fell off the stack", bx + 14, by + 32);

        g2.setFont(hudFont);
        g2.setColor(Color.WHITE);
        g2.drawString(String.format("Reached Altitude : %,.1f m", maxAltitude), bx + 14, by + 64);
        g2.drawString(String.format("Cleared Stages   : %d / 3", clearedStages), bx + 14, by + 88);

        g2.setColor(new Color(110, 255, 165));
        g2.drawString("Press [R] to restart from Stage 1", bx + 14, by + 138);
    }


    private void drawPhoneWorkDisguiseScreen(Graphics2D g2) {
        ProfessorType prof = patrolSystem.getSelectedProf();

        g2.setColor(new Color(242, 244, 247));
        g2.fillRect(phoneScreenX, phoneScreenY, phoneScreenW, phoneScreenH);

        g2.setColor(new Color(32, 36, 44));
        g2.fillRect(phoneScreenX, phoneScreenY, phoneScreenW, 26);

        g2.setFont(hudFont);
        g2.setColor(new Color(220, 230, 240));
        String headerTitle = switch (prof) {
            case KIM_YONGMAN -> "컴그디_강의자료.pdf (p.4-5)";
            case KIM_YEONJUN -> "자료구조및알고리즘_DP.pdf (p.2-3)";
            case MOON_JIYOUNG -> "고급프로그래밍_Thread.pdf (p.4-6)";
        };
        g2.drawString(headerTitle, phoneScreenX + 8, phoneScreenY + 17);

        if (patrolSystem.getState() == PatrolState.WRITING_BOARD) {
            g2.setColor(new Color(110, 225, 155));
            g2.drawString("[BOARD:B]", phoneScreenX + phoneScreenW - 68, phoneScreenY + 17);
        } else {
            g2.setColor(new Color(255, 155, 110));
            g2.drawString("[LOOKING]", phoneScreenX + phoneScreenW - 68, phoneScreenY + 17);
        }

        switch (prof) {
            case KIM_YONGMAN -> drawCgdiStudySlide(g2);
            case KIM_YEONJUN -> drawDsAlgoStudySlide(g2);
            case MOON_JIYOUNG -> drawAdvProgStudySlide(g2);
        }
    }

    private void drawCgdiStudySlide(Graphics2D g2) {
        int x0 = phoneScreenX + 12;
        int w = phoneScreenW - 24;

        int y1 = phoneScreenY + 36;
        int h1 = 295;
        g2.setColor(Color.WHITE);
        g2.fillRect(x0, y1, w, h1);
        g2.setColor(new Color(200, 205, 212));
        g2.drawRect(x0, y1, w, h1);

        g2.setColor(new Color(135, 35, 55));
        g2.setFont(new Font("SansSerif", Font.BOLD, 16));
        g2.drawString("> Step 1 - 집 형태 모델링", x0 + 12, y1 + 26);
        g2.setColor(new Color(135, 35, 55));
        g2.drawLine(x0 + 10, y1 + 34, x0 + w - 10, y1 + 34);

        g2.setColor(new Color(35, 35, 40));
        g2.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g2.drawString("• 오브젝트를 수평선 위로 올려 주기", x0 + 14, y1 + 54);
        g2.drawString("• 카메라 뷰 확인 → [N] View 탭 Camera to View", x0 + 14, y1 + 70);
        g2.drawString("• 카메라 각도 조정 후 Camera to View 해제", x0 + 14, y1 + 86);

        int vx = x0 + 120;
        int vy = y1 + 115;
        int vw = 185;
        int vh = 135;
        g2.setColor(new Color(62, 64, 70));
        g2.fillRect(vx, vy, vw, vh);
        g2.setColor(new Color(185, 190, 198));
        g2.fillPolygon(new int[]{vx + 25, vx + 95, vx + 95, vx + 25}, new int[]{vy + 22, vy + 45, vy + 105, vy + 82}, 4);
        g2.setColor(new Color(225, 228, 232));
        g2.fillPolygon(new int[]{vx + 95, vx + 160, vx + 160, vx + 95}, new int[]{vy + 45, vy + 22, vy + 82, vy + 105}, 4);
        g2.setColor(new Color(155, 160, 168));
        g2.fillPolygon(new int[]{vx + 25, vx + 95, vx + 160, vx + 90}, new int[]{vy + 82, vy + 105, vy + 82, vy + 62}, 4);

        g2.setColor(new Color(125, 35, 50));
        g2.setFont(new Font("SansSerif", Font.BOLD, 10));
        g2.drawString("컴퓨터그래픽디자인 · 집 형태 모델링", x0 + 12, y1 + h1 - 10);

        int y2 = phoneScreenY + 342;
        int h2 = 315;
        g2.setColor(Color.WHITE);
        g2.fillRect(x0, y2, w, h2);
        g2.setColor(new Color(200, 205, 212));
        g2.drawRect(x0, y2, w, h2);

        g2.setColor(new Color(135, 35, 55));
        g2.setFont(new Font("SansSerif", Font.BOLD, 16));
        g2.drawString("> Step 1 - 집 형태 모델링", x0 + 12, y2 + 26);
        g2.drawLine(x0 + 10, y2 + 34, x0 + w - 10, y2 + 34);

        g2.setColor(new Color(35, 35, 40));
        g2.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g2.drawString("• Solidify 모디파이어 Apply 완료", x0 + 14, y2 + 54);
        g2.drawString("• Loop Cut으로 수평선 3개 추가 (위쪽 간격 축소)", x0 + 14, y2 + 70);
        g2.drawString("• [Alt] + [E] → Extrude Faces Along Normals", x0 + 14, y2 + 86);
        g2.drawString("• Operation 패널에서 'Offset Even' 체크", x0 + 14, y2 + 102);

        int dx = x0 + 24;
        int dy = y2 + 124;
        g2.setColor(new Color(65, 68, 75));
        g2.fillRect(dx, dy, 105, 125);
        g2.setColor(new Color(230, 175, 115));
        g2.fillPolygon(new int[]{dx + 14, dx + 52, dx + 52, dx + 14}, new int[]{dy + 20, dy + 35, dy + 44, dy + 29}, 4);
        g2.fillPolygon(new int[]{dx + 52, dx + 92, dx + 92, dx + 52}, new int[]{dy + 35, dy + 20, dy + 29, dy + 44}, 4);

        g2.setColor(new Color(38, 40, 46));
        g2.fillRect(dx + 122, dy, 195, 155);
        g2.setColor(new Color(120, 210, 155));
        g2.setFont(new Font("Monospaced", Font.PLAIN, 10));
        g2.drawString("Viewport: Solid / Edit Mode", dx + 132, dy + 22);
        g2.drawString("LoopCut: 3 segments", dx + 132, dy + 42);
        g2.drawString("Offset Even: ON", dx + 132, dy + 62);
    }

    private void drawDsAlgoStudySlide(Graphics2D g2) {
        int x0 = phoneScreenX + 12;
        int w = phoneScreenW - 24;

        int y1 = phoneScreenY + 36;
        int h1 = 265;
        g2.setColor(Color.WHITE);
        g2.fillRect(x0, y1, w, h1);
        g2.setColor(new Color(200, 205, 212));
        g2.drawRect(x0, y1, w, h1);

        g2.setColor(new Color(25, 65, 105));
        g2.fillRect(x0, y1, w, 28);
        g2.setColor(Color.WHITE);
        g2.setFont(new Font("SansSerif", Font.BOLD, 13));
        g2.drawString("Section 00 생활 속 자료구조와 알고리즘", x0 + 10, y1 + 19);

        g2.setColor(new Color(25, 30, 35));
        g2.setFont(new Font("SansSerif", Font.BOLD, 12));
        g2.drawString("• 동적 계획법(Dynamic Programming)이란?", x0 + 10, y1 + 48);
        g2.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g2.drawString("• 큰 문제를 작게 쪼갠 뒤 중복 계산을 표에 저장해 재사용", x0 + 14, y1 + 66);
        g2.drawString("• 분할 정복과 달리 같은 계산이 반복될 때 메모이제이션 활용", x0 + 14, y1 + 82);

        int bx = x0 + 14;
        int by = y1 + 98;
        int bw = w - 28;
        int bh = 148;
        g2.setColor(new Color(235, 242, 250));
        g2.fillRoundRect(bx, by, bw, bh, 12, 12);
        g2.setColor(new Color(70, 115, 165));
        g2.setStroke(new BasicStroke(2.2f));
        g2.drawRoundRect(bx, by, bw, bh, 12, 12);

        g2.setColor(new Color(30, 45, 65));
        g2.setFont(new Font("SansSerif", Font.BOLD, 11));
        g2.drawString("문제 분할 → 부분 해 저장(DP Table) → 최적해 도출", bx + 12, by + 26);

        g2.setFont(new Font("Monospaced", Font.PLAIN, 10));
        g2.drawString("dp[i][w] = max(dp[i-1][w],", bx + 14, by + 58);
        g2.drawString("        dp[i-1][w-wt[i]] + val[i])", bx + 14, by + 78);

        g2.setFont(new Font("SansSerif", Font.PLAIN, 10));
        g2.drawString("시간복잡도: O(N·W) / 중복 연산 제거", bx + 14, by + 114);

        int y2 = phoneScreenY + 312;
        int h2 = 345;
        g2.setColor(Color.WHITE);
        g2.fillRect(x0, y2, w, h2);
        g2.setColor(new Color(200, 205, 212));
        g2.drawRect(x0, y2, w, h2);

        g2.setColor(new Color(145, 25, 85));
        g2.fillRect(x0, y2, w, 28);
        g2.setColor(Color.WHITE);
        g2.setFont(new Font("SansSerif", Font.BOLD, 13));
        g2.drawString("Section 01 동적 계획법의 등장 배경", x0 + 10, y2 + 19);

        g2.setColor(new Color(25, 30, 35));
        g2.setFont(new Font("SansSerif", Font.BOLD, 12));
        g2.drawString("• 배낭 문제(Knapsack Problem)의 개념", x0 + 10, y2 + 48);
        g2.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g2.drawString("• 무게 제한 내 최대 가치 물건을 담는 최적화 문제", x0 + 14, y2 + 68);
        g2.drawString("• 쪼갤 수 없으면 통째로 넣거나 제외 (0/1 배낭 문제)", x0 + 14, y2 + 86);

        String[] items = {"금괴 (6kg, 13억)", "수정 (4kg, 8억)", "진주 (5kg, 12억)", "루비 (3kg, 6억)"};
        Color[] itemCols = {new Color(235, 195, 65), new Color(110, 200, 235), new Color(220, 225, 235), new Color(225, 75, 105)};
        for (int i = 0; i < 4; i++) {
            int ix = x0 + 14 + (i % 2) * 176;
            int iy = y2 + 105 + (i / 2) * 75;
            g2.setColor(new Color(248, 249, 252));
            g2.fillRoundRect(ix, iy, 162, 62, 8, 8);
            g2.setColor(itemCols[i]);
            g2.fillOval(ix + 10, iy + 17, 26, 26);
            g2.setColor(new Color(30, 30, 35));
            g2.setFont(new Font("SansSerif", Font.BOLD, 10));
            g2.drawString(items[i], ix + 42, iy + 34);
        }

        g2.setColor(new Color(145, 25, 85));
        g2.setFont(new Font("SansSerif", Font.BOLD, 11));
        g2.drawString("• 브루트 포스: 모든 조합(2^N) 탐색 → DP로 단축", x0 + 14, y2 + 278);
    }

    private void drawAdvProgStudySlide(Graphics2D g2) {
        int x0 = phoneScreenX + 12;
        int w = phoneScreenW - 24;

        int y1 = phoneScreenY + 36;
        int h1 = 205;
        g2.setColor(Color.WHITE);
        g2.fillRect(x0, y1, w, h1);
        g2.setColor(new Color(200, 205, 212));
        g2.drawRect(x0, y1, w, h1);

        g2.setColor(new Color(150, 35, 45));
        g2.fillRect(x0, y1 + 8, 5, 22);
        g2.setFont(new Font("SansSerif", Font.BOLD, 16));
        g2.drawString("Thread", x0 + 16, y1 + 25);

        g2.setColor(new Color(30, 32, 36));
        g2.setFont(new Font("SansSerif", Font.BOLD, 11));
        g2.drawString("• 스레드 활용처", x0 + 12, y1 + 48);
        g2.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g2.drawString("• 대용량 데이터 처리를 병렬로 수행할 때", x0 + 18, y1 + 66);
        g2.drawString("• 네트워크 통신 / 다운로드 중 UI 멈춤 방지", x0 + 18, y1 + 84);
        g2.drawString("• 다수 클라이언트 요청 처리 서버 개발 시", x0 + 18, y1 + 102);

        g2.setColor(new Color(240, 244, 248));
        g2.fillRect(x0 + 14, y1 + 116, 160, 74);
        g2.fillRect(x0 + 184, y1 + 116, 164, 74);
        g2.setColor(new Color(50, 55, 65));
        g2.setFont(new Font("SansSerif", Font.BOLD, 10));
        g2.drawString("싱글 스레드 (순차 처리)", x0 + 22, y1 + 134);
        g2.drawString("멀티 스레드 (병렬 실행)", x0 + 192, y1 + 134);
        g2.setFont(new Font("Monospaced", Font.PLAIN, 10));
        g2.drawString("[T1] -> [T1] -> [T1]", x0 + 22, y1 + 162);
        g2.drawString("[T1] / [T2] / [T3]", x0 + 192, y1 + 162);

        int y2 = phoneScreenY + 250;
        int h2 = 195;
        g2.setColor(Color.WHITE);
        g2.fillRect(x0, y2, w, h2);
        g2.setColor(new Color(200, 205, 212));
        g2.drawRect(x0, y2, w, h2);

        g2.setColor(new Color(150, 35, 45));
        g2.fillRect(x0, y2 + 8, 5, 22);
        g2.setFont(new Font("SansSerif", Font.BOLD, 16));
        g2.drawString("Thread - 메인 스레드", x0 + 16, y2 + 25);

        g2.setColor(new Color(245, 247, 250));
        g2.fillRect(x0 + 14, y2 + 38, w - 28, 86);
        g2.setColor(new Color(180, 188, 198));
        g2.drawRect(x0 + 14, y2 + 38, w - 28, 86);
        g2.setColor(new Color(35, 45, 60));
        g2.setFont(new Font("Monospaced", Font.PLAIN, 10));
        g2.drawString("public static void main(String[] args) {", x0 + 22, y2 + 56);
        g2.drawString("    Thread worker = new Thread(() -> runTask());", x0 + 22, y2 + 74);
        g2.drawString("    worker.start();", x0 + 22, y2 + 92);
        g2.drawString("}", x0 + 22, y2 + 110);

        g2.setColor(new Color(35, 35, 40));
        g2.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g2.drawString("• 모든 스레드가 종료될 때까지 프로세스가 유지됨", x0 + 14, y2 + 144);
        g2.setColor(new Color(195, 45, 65));
        g2.drawString("• 메인 스레드 종료 후에도 작업 스레드가 살아있음", x0 + 14, y2 + 164);

        int y3 = phoneScreenY + 454;
        int h3 = 203;
        g2.setColor(Color.WHITE);
        g2.fillRect(x0, y3, w, h3);
        g2.setColor(new Color(200, 205, 212));
        g2.drawRect(x0, y3, w, h3);

        g2.setColor(new Color(150, 35, 45));
        g2.fillRect(x0, y3 + 8, 5, 22);
        g2.setFont(new Font("SansSerif", Font.BOLD, 16));
        g2.drawString("Thread - 작업 스레드", x0 + 16, y3 + 25);

        g2.setColor(new Color(35, 35, 40));
        g2.setFont(new Font("SansSerif", Font.PLAIN, 11));
        g2.drawString("• 병렬 작업 단위를 결정한 뒤 스레드 객체 생성", x0 + 14, y3 + 48);
        g2.drawString("• Java에서는 Thread 상속 또는 Runnable 구현 사용", x0 + 14, y3 + 66);

        g2.setColor(new Color(232, 242, 252));
        g2.fillRoundRect(x0 + 14, y3 + 82, 104, 48, 8, 8);
        g2.fillRoundRect(x0 + 130, y3 + 82, 104, 48, 8, 8);
        g2.fillRoundRect(x0 + 246, y3 + 82, 104, 48, 8, 8);
        g2.setColor(new Color(30, 50, 75));
        g2.setFont(new Font("SansSerif", Font.BOLD, 10));
        g2.drawString("메인 스레드", x0 + 36, y3 + 103);
        g2.drawString("작업 스레드1", x0 + 150, y3 + 103);
        g2.drawString("작업 스레드2", x0 + 266, y3 + 103);
        g2.setFont(new Font("SansSerif", Font.PLAIN, 9));
        g2.drawString("(프로그램 시작)", x0 + 32, y3 + 118);
        g2.drawString("(네트워크)", x0 + 158, y3 + 118);
        g2.drawString("(드로잉)", x0 + 278, y3 + 118);
    }

    private void drawOuterTopHud(Graphics2D g2) {
        g2.setColor(new Color(20, 24, 29));
        g2.fillRect(0, 0, width, 34);
        g2.setColor(new Color(55, 62, 72));
        g2.drawLine(0, 34, width, 34);

        g2.setFont(new Font("Monospaced", Font.BOLD, 12));
        g2.setColor(new Color(200, 215, 225));
        String soundLabel = SoundEngine.isMuted() ? "[M: MUTE]" : "[M: SOUND ON]";
        g2.drawString("Hide: [B/ESC] | " + soundLabel, 16, 22);

        if (postClearPhase == PostClearPhase.TEACHING_COMPLETE) {
            g2.setColor(new Color(255, 220, 95));
            g2.drawString(registeredProfName + " 교수 · " + registeredCourseName + " 수업 진행 중! [R]", 430, 22);
            return;
        }

        if (postClearPhase == PostClearPhase.PROFESSOR_REGISTRATION) {
            g2.setColor(new Color(130, 255, 190));
            g2.drawString("교수 등록 페이지: 이름·스타일·수업 이름을 입력하세요", 470, 22);
            return;
        }

        if (stageTransitionActive) {
            g2.setColor(new Color(120, 255, 175));
            g2.drawString(stagePassHeadline + " " + stagePassSubtext, 340, 22);
            return;
        }

        if (!gameStarted) {
            g2.setColor(new Color(110, 255, 175));
            g2.drawString(TerminalJumpGame.GAME_TITLE, 520, 22);
            return;
        }

        PatrolState pState = patrolSystem.getState();
        if (pState == PatrolState.ABOUT_TO_TURN || pState == PatrolState.LOOKING_BACK) {
            int pct = (int) Math.round(patrolSystem.getTurnGauge() * 100);
            boolean urgent = (pState == PatrolState.LOOKING_BACK) || (patrolSystem.getTurnGauge() > 0.7);
            g2.setColor(urgent ? new Color(255, 95, 95) : new Color(255, 205, 80));
            String warn = (pState == PatrolState.LOOKING_BACK)
                    ? "PROF TURNED AROUND! PRESS [B]!"
                    : String.format("PROF TURNING (%d%%) -> PRESS [B]!", pct);
            g2.drawString(warn, 540, 22);
        } else if (!patrolSystem.getStatusBanner().isEmpty()) {
            boolean isCaught = patrolSystem.getStatusBanner().contains("CAUGHT");
            g2.setColor(isCaught ? new Color(255, 105, 105) : new Color(110, 255, 175));
            g2.drawString(patrolSystem.getStatusBanner(), 520, 22);
        }
    }
}