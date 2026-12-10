package com.example.demo.service;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;

@RestController
@RequestMapping("/queen")
public class N_Queen {
    static final int N=4;
    static char[][]board=new char[N][N];

    public static boolean isvalid(int x,int y){
        for(int j=0;j<N;++j){
            if(board[x][j]=='Q'){
                return false;
            }
        }

        for(int i=0;i<N;++i){
            if(board[i][y]=='Q'){
                return false;
            }
        }

        for(int i=x-1,j=j=y-1;i>=0&&j>=0;--i,--j){
            if(board[i][j]=='Q'){
                return false;
            }
        }

        for(int i=x-1,j=y+1;i>=0 && j<N;--i,++j){
            if(board[i][j]=='Q'){
                return false;
            }
        }

        for(int i=x+1,j=y+1;i<N && j<N;++i,++j){
            if(board[i][j]=='Q'){
                return false;
            }
        }

        for(int i=x+1,j=y-1;i<N && j>=0;++i,--j){
            if(board[i][j]=='Q'){
                return false;
            }
        }

        return true;
    }

    public static void dfs(int row){
        if(row>=N) {
            for(int i=0;i<N;++i){
                for(int j=0;j<N;++j){
                    System.out.print(board[i][j]+" ");
                }
                System.out.println();
            }
            System.out.println();
            return;
        }

        for(int col=0;col<N;++col){
            if(!isvalid(row,col)){
                continue;
            }

            board[row][col]='Q';

            dfs(row+1);

            board[row][col]='.';
        }
    }

    @GetMapping("/run")
    public static String run(String[]args){
        for(int i=0;i<N;++i){
            Arrays.fill(board[i],'.');
        }
        dfs(0);
        return "four_queen_question";
    }
}
